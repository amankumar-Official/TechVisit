package com.techvisit.controller;

import com.techvisit.dto.review.ReviewDtos.Own;
import com.techvisit.dto.review.ReviewDtos.PublicReview;
import com.techvisit.dto.review.ReviewDtos.Submit;
import com.techvisit.dto.review.ReviewDtos.Vote;
import com.techvisit.security.SecurityUtils;
import com.techvisit.service.ReviewService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ReviewController {
    private final ReviewService reviews;

    @GetMapping("/api/public/reviews")
    public List<PublicReview> latest() {
        return reviews.latest(null);
    }

    @GetMapping("/api/reviews")
    public List<PublicReview> latestAuthenticated() {
        return reviews.latest("user:" + SecurityUtils.requireCurrentUser().getId());
    }

    @PostMapping("/api/reviews/{id}/vote")
    public PublicReview vote(
            @PathVariable Long id,
            @Valid @RequestBody Vote voteRequest
    ) {
        String voterKey = "user:" + SecurityUtils.requireCurrentUser().getId();
        return reviews.vote(id, voterKey, voteRequest.helpful());
    }

    @PutMapping("/api/customer/bookings/{jobNumber}/review")
    public Own submit(@PathVariable String jobNumber, @Valid @RequestBody Submit request) {
        return reviews.submit(jobNumber, SecurityUtils.requireCurrentUser().getId(), request);
    }
}
