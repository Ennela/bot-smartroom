package com.noah.smartroom;

/** Quyen cua nguoi dung bot. */
public enum Role {
    OWNER("Chủ phòng"),
    ADMIN("Quản lý"),
    VIEWER("Người xem"),
    PENDING("Chờ duyệt");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Duoc dieu khien thiet bi (bat tat den, hen gio, doi nguong). */
    public boolean canControl() {
        return this == OWNER || this == ADMIN;
    }

    /** Duoc xem so lieu. */
    public boolean canView() {
        return this != PENDING;
    }

    /** Nhan canh bao tu dong. */
    public boolean receivesAlerts() {
        return this == OWNER || this == ADMIN;
    }
}
