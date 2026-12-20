package com.techvisit.entity;

import com.techvisit.enums.IssueCategory;
import com.techvisit.enums.IssueOutcome;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.Serializable;
import java.util.List;

/**
 * Typed JSON element stored inside {@code job_cards.reported_issues}.
 *
 * <p>Immutable record design ensures the original customer-reported category,
 * symptom, and private details remain intact while technicians replace the list
 * with updated {@code outcome} and {@code resolution} entries.
 */
public record ReportedIssue(
        @NotBlank @Size(max = 64) String issueId,
        @NotNull IssueCategory category,
        @NotBlank @Size(max = 500) String symptom,
        @Size(max = 1000) String privateDetails,
        @NotNull IssueOutcome outcome,
        @Size(max = 1000) String resolution,
        @Size(max = 3) List<String> photoIds
) implements Serializable {

    public ReportedIssue {
        photoIds = photoIds == null ? List.of() : List.copyOf(photoIds);
    }

    public ReportedIssue(String issueId, IssueCategory category, String symptom, String privateDetails,
                         IssueOutcome outcome, String resolution) {
        this(issueId, category, symptom, privateDetails, outcome, resolution, List.of());
    }

    public ReportedIssue withOutcome(IssueOutcome updatedOutcome, String updatedResolution) {
        return new ReportedIssue(
                this.issueId,
                this.category,
                this.symptom,
                this.privateDetails,
                updatedOutcome,
                updatedResolution,
                this.photoIds
        );
    }
}
