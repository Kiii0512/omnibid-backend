package com.omnibid.enums;

public enum AnomalySeverity {
    LOW(1),
    MEDIUM(2),
    HIGH(3);

    private final int rank;

    AnomalySeverity(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }
}
