package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.ReportedIssue;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.JobCardPartRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.util.PricingCalculator;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates itemized PDF service invoices for closed (COMPLETED / UNRESOLVED) job cards using OpenPDF.
 */
@Service
@RequiredArgsConstructor
public class InvoicePdfService {

    private static final DateTimeFormatter DISPLAY_FMT =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm z");

    private final JobCardRepository jobCardRepository;
    private final JobCardPartRepository jobCardPartRepository;
    private final JobMapper jobMapper;
    private final TechVisitProperties properties;

    public record GeneratedInvoice(String jobNumber, byte[] pdfBytes) {
    }

    @Transactional(readOnly = true)
    public GeneratedInvoice generateInvoice(Long jobId) {
        JobCard job = jobCardRepository.findDetailById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job card not found."));
        if (!JobStatusPolicy.isInvoiceableClosed(job.getStatus())) {
            throw new ConflictException(
                    "PDF invoice can only be generated for closed (COMPLETED or UNRESOLVED) job cards.");
        }

        List<JobCardPart> parts = job.getEstimateApprovedAt() == null
                ? List.of()
                : jobCardPartRepository.findByJobCardIdOrderByAddedAtAscIdAsc(job.getId());
        PricingCalculator.Breakdown billing = PricingCalculator.calculateForJob(job, parts);
        ZoneId shopZone = properties.getShop().getTimeZone();

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(document, baos);
            document.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, new Color(21, 50, 67));
            Font subtitleFont = FontFactory.getFont(FontFactory.HELVETICA, 10, new Color(85, 95, 105));
            Font sectionFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, new Color(21, 50, 67));
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, Color.BLACK);
            Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 9.5f, Color.BLACK);

            Paragraph header = new Paragraph("TechVisit Service Center", titleFont);
            document.add(header);
            Paragraph subHeader = new Paragraph(
                    "At-Home Device Repair & Field Service Invoice  |  Job " + job.getJobNumber()
                            + "  |  Date: " + formatInstant(job.getCompletedAt(), shopZone)
                            + "  |  Status: " + job.getStatus(),
                    subtitleFont
            );
            subHeader.setSpacingAfter(14f);
            document.add(subHeader);

            PdfPTable metaTable = new PdfPTable(2);
            metaTable.setWidthPercentage(100);
            metaTable.setSpacingAfter(12f);
            addMetaCell(metaTable, "Customer & Visit Address", buildCustomerBlock(job), boldFont, bodyFont);
            addMetaCell(metaTable, "Device & Technician", buildDeviceBlock(job, shopZone), boldFont, bodyFont);
            document.add(metaTable);

            if (job.getDiagnosis() != null && !job.getDiagnosis().isBlank()) {
                Paragraph diagTitle = new Paragraph("Diagnosis", sectionFont);
                diagTitle.setSpacingAfter(3f);
                document.add(diagTitle);
                Paragraph diagBody = new Paragraph(job.getDiagnosis(), bodyFont);
                diagBody.setSpacingAfter(10f);
                document.add(diagBody);
            }

            Paragraph issuesTitle = new Paragraph("Reported Issues & Outcomes", sectionFont);
            issuesTitle.setSpacingAfter(4f);
            document.add(issuesTitle);

            PdfPTable issuesTable = new PdfPTable(new float[]{1.4f, 3.2f, 1.1f, 3.0f});
            issuesTable.setWidthPercentage(100);
            issuesTable.setSpacingAfter(12f);
            issuesTable.setHeaderRows(1);
            addTableHeader(issuesTable, boldFont, "Category", "Symptom", "Outcome", "Resolution");
            for (ReportedIssue issue : job.getReportedIssues()) {
                addCell(issuesTable, issue.category().name(), bodyFont, Element.ALIGN_LEFT);
                addCell(issuesTable, issue.symptom(), bodyFont, Element.ALIGN_LEFT);
                addCell(issuesTable, issue.outcome().name(), bodyFont, Element.ALIGN_LEFT);
                addCell(issuesTable, issue.resolution() != null ? issue.resolution() : "-", bodyFont, Element.ALIGN_LEFT);
            }
            document.add(issuesTable);

            Paragraph partsTitle = new Paragraph("Spare Parts & Labor Breakdown", sectionFont);
            partsTitle.setSpacingAfter(4f);
            document.add(partsTitle);

            PdfPTable partsTable = new PdfPTable(new float[]{3.0f, 1.5f, 0.8f, 1.3f, 1.4f});
            partsTable.setWidthPercentage(100);
            partsTable.setSpacingAfter(10f);
            partsTable.setHeaderRows(1);
            addTableHeader(partsTable, boldFont, "Part Name", "SKU", "Qty", "Unit (INR)", "Line Total (INR)");
            if (parts.isEmpty()) {
                PdfPCell emptyCell = new PdfPCell(new Phrase("No spare parts replaced during visit.", bodyFont));
                emptyCell.setColspan(5);
                emptyCell.setPadding(6f);
                partsTable.addCell(emptyCell);
            } else {
                for (JobCardPart part : parts) {
                    BigDecimal lineTotal = part.getUnitPriceAtUse()
                            .multiply(BigDecimal.valueOf(part.getQuantityUsed()))
                            .setScale(2, RoundingMode.HALF_UP);
                    addCell(partsTable, part.getPartNameAtUse(), bodyFont, Element.ALIGN_LEFT);
                    addCell(partsTable, part.getSkuAtUse(), bodyFont, Element.ALIGN_LEFT);
                    addCell(partsTable, String.valueOf(part.getQuantityUsed()), bodyFont, Element.ALIGN_RIGHT);
                    addCell(partsTable, part.getUnitPriceAtUse().toPlainString(), bodyFont, Element.ALIGN_RIGHT);
                    addCell(partsTable, lineTotal.toPlainString(), bodyFont, Element.ALIGN_RIGHT);
                }
            }
            document.add(partsTable);

            PdfPTable totalsTable = new PdfPTable(new float[]{3.5f, 1.5f});
            totalsTable.setWidthPercentage(55);
            totalsTable.setHorizontalAlignment(Element.ALIGN_RIGHT);
            totalsTable.setSpacingAfter(12f);
            addTotalRow(totalsTable, "Parts Subtotal", "INR " + billing.partsSubtotal(), bodyFont, false);
            addTotalRow(totalsTable, "Labor Charge", "INR " + billing.laborCharge(), bodyFont, false);
            addTotalRow(totalsTable, "Taxable Subtotal", "INR " + billing.subtotal(), bodyFont, false);
            addTotalRow(totalsTable, "Tax (" + job.getTaxPercent() + "%)", "INR " + billing.taxAmount(), bodyFont, false);
            addTotalRow(totalsTable, "Total Cost", "INR " + billing.totalCost(), boldFont, true);
            addTotalRow(totalsTable, "Advance Paid", "INR " + billing.advancePaid(), bodyFont, false);
            addTotalRow(totalsTable, "Net Balance Due", "INR " + billing.balanceDue(), boldFont, true);
            document.add(totalsTable);

            if (job.getClosingSummary() != null && !job.getClosingSummary().isBlank()) {
                Paragraph closingTitle = new Paragraph("Closing Summary", sectionFont);
                closingTitle.setSpacingAfter(3f);
                document.add(closingTitle);
                document.add(new Paragraph(job.getClosingSummary(), bodyFont));
            }

            document.close();
            return new GeneratedInvoice(job.getJobNumber(), baos.toByteArray());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to render PDF invoice for job " + job.getJobNumber(), ex);
        }
    }

    private String buildCustomerBlock(JobCard job) {
        StringBuilder sb = new StringBuilder();
        sb.append("Contact: ").append(job.getContactName()).append('\n');
        sb.append("Phone: ").append(job.getCustomer().getPhone()).append('\n');
        if (job.getCustomer().getEmail() != null) {
            sb.append("Email: ").append(job.getCustomer().getEmail()).append('\n');
        }
        sb.append("Address: ").append(job.getAddressLine()).append('\n');
        sb.append(job.getArea()).append(", ").append(job.getCity()).append(" - ").append(job.getPostalCode());
        return sb.toString();
    }

    private String buildDeviceBlock(JobCard job, ZoneId shopZone) {
        StringBuilder sb = new StringBuilder();
        sb.append("Device: ").append(job.getDeviceType()).append(" - ").append(job.getDeviceBrandModel()).append('\n');
        if (job.getSerialOrImei() != null) {
            sb.append("Serial / IMEI: ").append(job.getSerialOrImei()).append('\n');
        }
        if (job.getTechnician() != null) {
            sb.append("Technician: ").append(job.getTechnician().getFullName())
                    .append(" (").append(jobMapper.formatStaffReference(job.getTechnician())).append(")\n");
        }
        sb.append("Visit Window: ").append(formatInstant(job.getVisitStart(), shopZone)).append('\n');
        sb.append("Closed At: ").append(formatInstant(job.getCompletedAt(), shopZone));
        return sb.toString();
    }

    private String formatInstant(Instant instant, ZoneId zone) {
        if (instant == null) {
            return "-";
        }
        return DISPLAY_FMT.format(instant.atZone(zone));
    }

    private void addMetaCell(PdfPTable table, String heading, String body, Font headingFont, Font bodyFont) {
        PdfPCell cell = new PdfPCell();
        cell.setPadding(8f);
        cell.setBorderColor(new Color(210, 218, 226));
        cell.addElement(new Paragraph(heading, headingFont));
        cell.addElement(new Paragraph(body, bodyFont));
        table.addCell(cell);
    }

    private void addTableHeader(PdfPTable table, Font font, String... labels) {
        for (String label : labels) {
            PdfPCell cell = new PdfPCell(new Phrase(label, font));
            cell.setBackgroundColor(new Color(238, 243, 248));
            cell.setBorderColor(new Color(210, 218, 226));
            cell.setPadding(5f);
            table.addCell(cell);
        }
    }

    private void addCell(PdfPTable table, String text, Font font, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setHorizontalAlignment(align);
        cell.setBorderColor(new Color(220, 226, 232));
        cell.setPadding(5f);
        table.addCell(cell);
    }

    private void addTotalRow(PdfPTable table, String label, String amount, Font font, boolean shaded) {
        PdfPCell labelCell = new PdfPCell(new Phrase(label, font));
        labelCell.setPadding(5f);
        labelCell.setBorderColor(new Color(220, 226, 232));
        PdfPCell valueCell = new PdfPCell(new Phrase(amount, font));
        valueCell.setPadding(5f);
        valueCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
        valueCell.setBorderColor(new Color(220, 226, 232));
        if (shaded) {
            Color bg = new Color(238, 243, 248);
            labelCell.setBackgroundColor(bg);
            valueCell.setBackgroundColor(bg);
        }
        table.addCell(labelCell);
        table.addCell(valueCell);
    }
}
