package com.techvisit.service;

import com.techvisit.enums.JobStatus;
import com.techvisit.exception.BadRequestException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.security.TechVisitUserPrincipal;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

@Service
@Slf4j
public class RepairPhotoService {
    private final JobCardRepository jobs;
    private final Clock clock;
    private final Path directory;

    public RepairPhotoService(JobCardRepository jobs, Clock clock, @Value("${techvisit.photo-directory}") String folder) {
        this.jobs = jobs;
        this.clock = clock;
        this.directory = Path.of(folder).toAbsolutePath().normalize();
    }

    // Run image processing before the booking transaction acquires any scheduling locks.
    public <T> T withPhotos(int issueCount, MultiValueMap<String, MultipartFile> parts,
                           Function<Map<Integer, List<String>>, T> create) {
        Map<Integer, List<String>> byIssue = new HashMap<>();
        List<Path> written = new ArrayList<>();
        try {
            for (var entry : parts.entrySet()) {
                String field = entry.getKey();
                if ("booking".equals(field)) {
                    if (entry.getValue().size() != 1) throw new BadRequestException("Provide one booking.");
                    continue;
                }
                if (!field.matches("photos_(0|[1-9][0-9]?)")) throw new BadRequestException("Unexpected photo field.");
                int index = Integer.parseInt(field.substring(7));
                if (index >= issueCount) throw new BadRequestException("The photo has no matching problem.");
                if (entry.getValue().size() > 3) throw new BadRequestException("Use up to 3 photos per problem.");
                List<String> ids = new ArrayList<>();
                for (var file : entry.getValue()) {
                    BufferedImage image = decode(file);
                    String id = UUID.randomUUID().toString();
                    try {
                        Files.createDirectories(directory);
                        write(image, 2560, path(id, false), written);
                        write(image, 360, path(id, true), written);
                    } catch (IOException ex) {
                        throw new UncheckedIOException("Could not store repair photo.", ex);
                    } finally {
                        image.flush();
                    }
                    ids.add(id);
                }
                byIssue.put(index, List.copyOf(ids));
            }
            return create.apply(byIssue);
        } catch (RuntimeException failure) {
            for (Path file : written) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ex) {
                    log.warn("Could not remove an unused repair photo.", ex);
                }
            }
            throw failure;
        }
    }

    private BufferedImage decode(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 5L * 1024 * 1024) {
            throw new BadRequestException("Each photo must be non-empty and no larger than 5 MB.");
        }
        try (var raw = file.getInputStream(); var stream = new MemoryCacheImageInputStream(raw)) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                String type = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!List.of("jpeg", "jpg", "png", "webp").contains(type)) throw invalid();
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > 16384 || height > 16384 || (long) width * height > 50_000_000L) {
                    throw new BadRequestException("Choose a smaller photo of up to 50 megapixels.");
                }
                var options = reader.getDefaultReadParam();
                int sample = Math.max(1, Math.max(width, height) / 2560);
                options.setSourceSubsampling(sample, sample, 0, 0);
                BufferedImage decoded = reader.read(0, options);
                if (decoded == null) throw invalid();
                return decoded;
            } finally {
                reader.dispose();
            }
        } catch (BadRequestException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalid();
        }
    }

    private BadRequestException invalid() {
        return new BadRequestException("Choose a readable JPEG, PNG or WebP photo.");
    }

    private void write(BufferedImage source, int edge, Path target, List<Path> written) throws IOException {
        double ratio = Math.min(1, (double) edge / Math.max(source.getWidth(), source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int h = Math.max(1, (int) Math.round(source.getHeight() * ratio));
        BufferedImage result = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = result.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, w, h, Color.WHITE, null);
        } finally {
            g.dispose();
        }
        Files.createFile(target);
        written.add(target);
        try (var out = Files.newOutputStream(target)) {
            if (!ImageIO.write(result, "jpeg", out)) throw new IOException("Image conversion failed.");
        } finally {
            result.flush();
        }
    }

    private Path path(String id, boolean thumbnail) {
        return directory.resolve(id + (thumbnail ? "-small.jpg" : ".jpg"));
    }

    @Transactional(readOnly = true)
    public Resource read(String number, UUID id, boolean thumbnail, TechVisitUserPrincipal user) {
        var job = jobs.findDetailByJobNumber(number).orElseThrow(this::missing);
        boolean allowed = user.isActive() && switch (user.getRole()) {
            case ADMIN -> true;
            case CUSTOMER -> job.getCustomer().getUser() != null
                    && user.getId().equals(job.getCustomer().getUser().getId());
            case TECHNICIAN -> job.getTechnician() == null
                    ? job.getStatus() == JobStatus.OPEN && !job.getVisitStart().isBefore(clock.instant())
                    : user.getId().equals(job.getTechnician().getId());
        };
        if (!allowed || job.getReportedIssues().stream().noneMatch(i -> i.photoIds().contains(id.toString()))) {
            throw missing();
        }
        var resource = new FileSystemResource(path(id.toString(), thumbnail));
        if (!resource.isReadable()) throw missing();
        return resource;
    }

    private ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Photo not available.");
    }
}
