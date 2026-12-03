package com.kryonac.kryonAC.prediction;

/**
 * Outcome of comparing an actual movement to simulator bounds.
 */
public record PredictionResult(
        double horizontalOffset,
        double verticalOffset,
        double maxHorizontalAllowed,
        double maxVerticalUpAllowed,
        double maxVerticalDownAllowed,
        boolean withinHorizontalBounds,
        boolean withinVerticalBounds,
        String detail
) {
    public boolean withinBounds() {
        return withinHorizontalBounds && withinVerticalBounds;
    }

    public static PredictionResult skipped(String reason) {
        return new PredictionResult(0, 0, 0, 0, 0, true, true, reason);
    }
}
