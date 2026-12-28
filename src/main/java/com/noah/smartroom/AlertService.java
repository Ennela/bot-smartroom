package com.noah.smartroom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Canh bao tu dong, dung 2 nguong de khong spam.
 * Phat su kien Notice; bot nao dang bat se tu gui di.
 */
@Service
public class AlertService {

    private static final double GAP = 1.0;   // chenh lech giua nguong bao va nguong reset

    private final RoomState state;
    private final ApplicationEventPublisher events;

    @Value("${alert.temp-high}")
    private volatile double tempHigh;

    @Value("${alert.offline-seconds}")
    private long offlineSeconds;

    private boolean hotAlerted = false;
    private boolean offlineAlerted = false;

    public AlertService(RoomState state, ApplicationEventPublisher events) {
        this.state = state;
        this.events = events;
    }

    public double getTempHigh() {
        return tempHigh;
    }

    public void setTempHigh(double value) {
        this.tempHigh = value;
        this.hotAlerted = false;   // cho phep bao lai theo nguong moi
    }

    private void sendAlert(String text) {
        events.publishEvent(new Notice(text));
    }

    @EventListener
    public void onSensor(MqttService.SensorEvent e) {
        if (offlineAlerted) {
            offlineAlerted = false;
            sendAlert("✅ Thiết bị đã hoạt động trở lại.");
        }

        if (!"nhietdo".equals(e.field()) || state.getTemperature() == null) {
            return;
        }
        double t = state.getTemperature();
        if (t > tempHigh && !hotAlerted) {
            hotAlerted = true;
            sendAlert(String.format("🔥 Cảnh báo: phòng đang nóng %.1f °C (ngưỡng %.1f)", t, tempHigh));
        } else if (t < tempHigh - GAP && hotAlerted) {
            hotAlerted = false;
            sendAlert(String.format("❄️ Nhiệt độ đã giảm còn %.1f °C", t));
        }
    }

    /** Moi 10 giay kiem tra node con song khong. */
    @Scheduled(fixedRate = 10_000)
    public void checkOffline() {
        Instant last = state.getLastSeen();
        if (last == null || offlineAlerted) {
            return;
        }
        if (Instant.now().getEpochSecond() - last.getEpochSecond() > offlineSeconds) {
            offlineAlerted = true;
            sendAlert("⚠️ Mất kết nối với thiết bị quá " + offlineSeconds + " giây.");
        }
    }
}
