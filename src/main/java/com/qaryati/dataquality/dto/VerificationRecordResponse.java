
package com.qaryati.dataquality.dto;

import com.qaryati.dataquality.entity.VerificationRecord;
import com.qaryati.dataquality.enums.VerificationDecision;
import com.qaryati.dataquality.enums.VerificationOrigin;

import java.time.OffsetDateTime;

public record VerificationRecordResponse(
        Long id,
        String entityType,
        Long entityId,
        Long reviewerUserId,
        VerificationDecision decision,
        String reason,
        OffsetDateTime reviewedAt,
        /* MANUAL or CANONICAL; null only for legacy, unclassified rows. Protected responses only. */
        VerificationOrigin origin
) {

    public static VerificationRecordResponse fromEntity(
            VerificationRecord record
    ) {
        return new VerificationRecordResponse(
                record.getId(),
                record.getEntityType(),
                record.getEntityId(),
                record.getReviewerUserId(),
                record.getDecision(),
                record.getReason(),
                record.getReviewedAt(),
                record.getOrigin()
        );
    }
}
