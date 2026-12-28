package com.noah.smartroom;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Trang thai moi nhat cua phong + lich su ngan han, luu trong RAM. */
@Component
public class RoomState {

    /** Mot lan do nhiet do. */
    public record Reading(Instant time, double temperature) { }

    private static final int MAX_HISTORY = 720;   // ~1 gio neu gui moi 5 giay

    private volatile Double temperature;
    private volatile Double humidity;
    private volatile Double lux;
    private volatile boolean ledOn;
    private volatile boolean fanOn;
    private volatile boolean motion;
    private volatile boolean autoMode = true;
    private volatile Instant lastSeen;
    private final Deque<Reading> history = new ArrayDeque<>();

    public void update(String field, String value) {
        lastSeen = Instant.now();
        try {
            double v = Double.parseDouble(value.trim());
            switch (field) {
                case "nhietdo" -> {
                    temperature = v;
                    addHistory(v);
                }
                case "doam" -> humidity = v;
                case "lux" -> lux = v;
                case "den" -> ledOn = v > 0;        // trang thai that do ESP32 bao ve
                case "quat" -> fanOn = v > 0;
                case "nguoi" -> motion = v > 0;
                case "tudong" -> autoMode = v > 0;
                default -> { }
            }
        } catch (NumberFormatException ignored) {
            // bo qua tin khong phai so
        }
    }

    private synchronized void addHistory(double t) {
        history.addLast(new Reading(Instant.now(), t));
        while (history.size() > MAX_HISTORY) {
            history.removeFirst();
        }
    }

    public synchronized List<Reading> getHistory() {
        return new ArrayList<>(history);
    }

    public String summary() {
        if (lastSeen == null) {
            return "Chưa nhận được dữ liệu từ thiết bị.";
        }
        long ago = Instant.now().getEpochSecond() - lastSeen.getEpochSecond();
        return String.format(
                "🌡 Nhiệt độ: %s °C%n💧 Độ ẩm: %s %%%n☀️ Ánh sáng: %s lux%n🚶 Có người: %s%n"
                        + "💡 Đèn: %s%n🌀 Quạt: %s%n⚙️ Chế độ: %s%n⏱ Cập nhật %d giây trước",
                fmt(temperature), fmt(humidity), fmt(lux),
                motion ? "CÓ" : "KHÔNG",
                ledOn ? "BẬT" : "TẮT",
                fanOn ? "BẬT" : "TẮT",
                autoMode ? "Tự động" : "Thủ công", ago);
    }

    private String fmt(Double d) {
        return d == null ? "--" : String.format("%.1f", d);
    }

    public Double getTemperature() { return temperature; }
    public Double getHumidity() { return humidity; }
    public Double getLux() { return lux; }
    public boolean isLedOn() { return ledOn; }
    public void setLedOn(boolean ledOn) { this.ledOn = ledOn; }
    public boolean isFanOn() { return fanOn; }
    public void setFanOn(boolean fanOn) { this.fanOn = fanOn; }
    public boolean isMotion() { return motion; }
    public boolean isAutoMode() { return autoMode; }
    public void setAutoMode(boolean autoMode) { this.autoMode = autoMode; }
    public Instant getLastSeen() { return lastSeen; }
}
