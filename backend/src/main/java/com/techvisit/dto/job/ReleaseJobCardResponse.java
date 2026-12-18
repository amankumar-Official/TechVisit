package com.techvisit.dto.job;

import com.techvisit.enums.JobStatus;

public record ReleaseJobCardResponse(
        String jobNumber,
        JobStatus status
) {
}
