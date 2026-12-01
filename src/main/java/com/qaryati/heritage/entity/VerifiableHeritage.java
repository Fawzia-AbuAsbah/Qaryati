package com.qaryati.heritage.entity;

/** Internal Heritage lifecycle contract. Owning services supply authorization, locking and audit. */
public interface VerifiableHeritage {
    Long getId();
    Long getVillageId();
    VerificationStatus getVerificationStatus();
    void verifyDraft();
    void reopenForRevision();
}
