package com.noah.smartroom;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Xu ly lenh thiet bi (xem so lieu, dieu khien den...).
 * Kiem tra quyen nam o ZaloBot; class nay chi thuc hien lenh.
 */
@Service
public class CommandService {

    /** Ket qua tra ve: chu, va co the kem link anh. */
    public record Reply(String text, String photoUrl) {
        static Reply of(String text) {
            return new Reply(text, null);
        }
    }

    private static final DateTimeFormatter HHMM =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final RoomState state;
    private final MqttService mqtt;
    private final AlertService alerts;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json = new ObjectMapper();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> offTask;

    public CommandService(RoomState state, MqttService mqtt, AlertService alerts,
                          ApplicationEventPublisher events) {
        this.state = state;
        this.mqtt = mqtt;
        this.alerts = alerts;
        this.events = events;
    }

    /** Chuan hoa ten lenh: "batden", "/BatDen" -> "/batden". */
    public static String commandOf(String text) {
        String t = text == null ? "" : text.trim();
        if (!t.startsWith("/")) {
            t = "/" + t;
        }
        return t.split("\\s+")[0].toLowerCase();
    }

    /** Tham so thu n (bat dau tu 1) cua lenh, hoac null. */
    public static String argOf(String text, int n) {
        String[] parts = (text == null ? "" : text.trim()).split("\\s+");
        return parts.length > n ? parts[n] : null;
    }

    /** Lenh chi doc - nguoi xem dung duoc. */
    public static boolean isReadOnly(String cmd) {
        return cmd.equals("/trangthai") || cmd.equals("/bieudo");
    }

    /** Lenh dieu khien thiet bi - chu phong va quan ly dung duoc. */
    public static boolean isDeviceCommand(String cmd) {
        return switch (cmd) {
            case "/trangthai", "/bieudo", "/batden", "/tatden", "/batquat", "/tatquat",
                 "/tudong", "/hengio", "/nguong" -> true;
            default -> false;
        };
    }

    public Reply handle(String text) {
        String cmd = commandOf(text);
        String arg = argOf(text, 1);

        return switch (cmd) {
            case "/trangthai" -> Reply.of(state.summary());
            case "/batden" -> {
                cancelTimer();
                mqtt.sendLed(true);
                yield Reply.of("💡 Đã bật đèn");
            }
            case "/tatden" -> {
                cancelTimer();
                mqtt.sendLed(false);
                yield Reply.of("🌑 Đã tắt đèn");
            }
            case "/batquat" -> {
                mqtt.sendFan(true);
                yield Reply.of("🌀 Đã bật quạt");
            }
            case "/tatquat" -> {
                mqtt.sendFan(false);
                yield Reply.of("🌀 Đã tắt quạt");
            }
            case "/tudong" -> {
                mqtt.sendAuto(true);
                yield Reply.of("⚙️ Đã bật chế độ tự động: đèn và quạt sẽ tự bật tắt theo cảm biến.");
            }
            case "/hengio" -> timer(arg);
            case "/bieudo" -> chart();
            case "/nguong" -> threshold(arg);
            default -> Reply.of("Không hiểu lệnh. Gõ 0 để xem menu.");
        };
    }

    private Reply timer(String arg) {
        int minutes;
        try {
            minutes = Integer.parseInt(arg);
            if (minutes < 1 || minutes > 240) throw new NumberFormatException();
        } catch (Exception e) {
            return Reply.of("Cách dùng: /hengio 10  (từ 1 đến 240 phút)");
        }
        cancelTimer();
        mqtt.sendLed(true);
        synchronized (this) {
            offTask = timer.schedule(() -> {
                mqtt.sendLed(false);
                events.publishEvent(new Notice("⏰ Hết giờ hẹn, đã tắt đèn."));
            }, minutes, TimeUnit.MINUTES);
        }
        return Reply.of("💡 Đã bật đèn, sẽ tự tắt sau " + minutes + " phút.");
    }

    private synchronized void cancelTimer() {
        if (offTask != null) {
            offTask.cancel(false);
            offTask = null;
        }
    }

    private Reply threshold(String arg) {
        if (arg == null) {
            return Reply.of(String.format("Ngưỡng hiện tại: %.1f °C%nĐổi: /nguong 30", alerts.getTempHigh()));
        }
        try {
            double v = Double.parseDouble(arg.replace(",", "."));
            if (v < 10 || v > 60) throw new NumberFormatException();
            alerts.setTempHigh(v);
            return Reply.of(String.format("✅ Đã đặt ngưỡng cảnh báo %.1f °C", v));
        } catch (NumberFormatException e) {
            return Reply.of("Ngưỡng phải là số từ 10 đến 60. Ví dụ: /nguong 30");
        }
    }

    /** Tao link anh bieu do nhiet do bang quickchart.io. */
    private Reply chart() {
        List<RoomState.Reading> all = state.getHistory();
        if (all.size() < 2) {
            return Reply.of("Chưa đủ dữ liệu để vẽ biểu đồ, đợi thêm ít phút.");
        }
        int step = Math.max(1, all.size() / 30);   // toi da ~30 diem, URL khong qua dai
        List<String> labels = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        for (int i = 0; i < all.size(); i += step) {
            RoomState.Reading r = all.get(i);
            labels.add(HHMM.format(r.time()));
            values.add(Math.round(r.temperature() * 10) / 10.0);
        }

        try {
            Map<String, Object> dataset = new LinkedHashMap<>();
            dataset.put("label", "Nhiệt độ (°C)");
            dataset.put("data", values);
            dataset.put("fill", false);
            dataset.put("borderColor", "#e4572e");
            dataset.put("pointRadius", 0);

            Map<String, Object> config = new LinkedHashMap<>();
            config.put("type", "line");
            config.put("data", Map.of("labels", labels, "datasets", List.of(dataset)));

            String url = "https://quickchart.io/chart?w=600&h=300&c="
                    + URLEncoder.encode(json.writeValueAsString(config), StandardCharsets.UTF_8);

            long minutes = Math.max(1, (all.get(all.size() - 1).time().getEpochSecond()
                    - all.get(0).time().getEpochSecond()) / 60);
            return new Reply("🌡 Nhiệt độ " + minutes + " phút gần nhất", url);
        } catch (Exception e) {
            return Reply.of("Không vẽ được biểu đồ lúc này.");
        }
    }
}
