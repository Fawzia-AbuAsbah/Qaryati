package com.qaryati.dataquality.enums;

/**
 * Server-assigned origin of a verification decision. Never accepted from clients.
 * MANUAL: advisory decision posted through POST /api/v1/verifications; never changes entity status.
 * CANONICAL: written by an owning module's canonical workflow in the same transaction as the
 * status change it records (currently Village verify and reopen only).
 * Rows created before this column existed are left NULL: legacy and unclassified.
 */
public enum VerificationOrigin {
    MANUAL,
    CANONICAL
}
