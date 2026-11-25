package ca.ucalgary.seng696.snowplow.domain;

/** Physical completion of exactly one demand; unique per demandId. */
public record ServiceReceipt(String receiptId, String assignmentId, String demandId, String packageId,
                             int stepSequence, int completedTick, int completionOrdinal) {
}
