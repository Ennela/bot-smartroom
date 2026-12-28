package com.noah.smartroom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.*;

/**
 * Bot Zalo (Zalo Bot Platform), long polling, co phan quyen.
 * API: POST https://bot-api.zaloplatforms.com/bot{TOKEN}/{method}, body JSON.
 */
@Component
public class ZaloBot {

    private static final Logger log = LoggerFactory.getLogger(ZaloBot.class);
    private static final int MAX_LEN = 2000;   // Zalo gioi han 2000 ky tu/tin

    /** Menu danh so: go so thay cho lenh. */
    private static final Map<String, String> SHORTCUTS = Map.of(
            "0", "/menu",
            "1", "/trangthai",
            "2", "/bieudo",
            "3", "/batden",
            "4", "/tatden",
            "5", "/batquat",
            "6", "/tatquat",
            "7", "/tudong",
            "8", "/danhsach");

    private static final String HELP_VIEWER = """
            📋 MENU — gõ số để chọn
            1️⃣ Trạng thái phòng
            2️⃣ Biểu đồ nhiệt độ""";

    private static final String HELP_CONTROL = """

            3️⃣ Bật đèn      4️⃣ Tắt đèn
            5️⃣ Bật quạt     6️⃣ Tắt quạt
            7️⃣ Về chế độ tự động

            ⌨️ Lệnh thêm:
            /hengio 10 - bật đèn, tự tắt sau 10 phút
            /nguong 30 - đổi ngưỡng cảnh báo""";

    private static final String HELP_OWNER = """

            👥 Phân quyền:
            8️⃣ Danh sách người dùng
            /cap <số> xem - cấp quyền xem
            /cap <số> quanly - cấp quyền quản lý
            /thuhoi <số> - thu hồi quyền""";

    private static final String HELP_FOOTER = "\n\nGõ 0 để xem lại menu.";

    private final CommandService commands;
    private final RoleService roles;
    private final RestClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final boolean enabled;

    /** getUpdates cua Zalo khong co offset -> tu loc tin trung theo message_id. */
    private final Set<String> seen = Collections.newSetFromMap(new LinkedHashMap<String, Boolean>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) {
            return size() > 500;
        }
    });

    public ZaloBot(CommandService commands, RoleService roles,
                   @Value("${zalo.token:}") String token) {
        this.commands = commands;
        this.roles = roles;
        this.enabled = !token.isBlank() && !token.startsWith("DAN_");

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(45_000);   // lon hon timeout long polling (30s)

        this.http = RestClient.builder()
                .baseUrl("https://bot-api.zaloplatforms.com/bot" + token.trim())
                .requestFactory(factory)
                .build();

        log.info("Zalo bot: {}", enabled ? "BAT" : "TAT (chua co zalo.token)");
    }

    // ===================== NHAN TIN =====================

    @Scheduled(fixedDelay = 500)
    public void poll() {
        if (!enabled) return;
        try {
            JsonNode res = call("getUpdates", Map.of("timeout", "30"));
            if (res == null) return;

            if (!res.path("ok").asBoolean()) {
                int code = res.path("error_code").asInt(res.path("errorCode").asInt());
                if (code == 408) return;   // khong co tin moi trong 30s - binh thuong
                log.warn("Zalo getUpdates loi {}: {}", code, res.path("description").asText());
                sleep(5000);
                return;
            }

            JsonNode result = res.path("result");
            if (result.isArray()) {
                for (JsonNode u : result) handleUpdate(u);
            } else if (result.isObject() && result.size() > 0) {
                handleUpdate(result);
            }
        } catch (Exception e) {
            log.warn("Loi goi Zalo: {}", e.getMessage());
            sleep(5000);
        }
    }

    private void handleUpdate(JsonNode u) {
        if (!"message.text.received".equals(u.path("event_name").asText())) {
            return;   // bo qua anh, sticker...
        }
        JsonNode msg = u.path("message");
        String messageId = msg.path("message_id").asText();
        if (!messageId.isEmpty() && !seen.add(messageId)) {
            return;   // tin da xu ly
        }
        String chatId = msg.path("chat").path("id").asText();
        JsonNode from = msg.path("from");
        String name = from.path("display_name").asText(from.path("name").asText("Không tên"));
        String text = msg.path("text").asText("").trim();
        log.info("Zalo << {} ({}): {}", name, chatId, text);

        try {
            handle(chatId, name, text);
        } catch (Exception e) {
            log.error("Loi xu ly lenh", e);
            sendText(chatId, "Có lỗi khi xử lý lệnh.");
        }
    }

    // ===================== PHAN QUYEN =====================

    private void handle(String chatId, String name, String rawText) {
        // Go so -> doi thanh lenh tuong ung
        String text = SHORTCUTS.getOrDefault(rawText.trim(), rawText);
        String cmd = CommandService.commandOf(text);
        Optional<RoleService.Member> me = roles.get(chatId);

        // Chua co chu phong: nguoi dau tien go /start thanh chu
        if (!roles.hasOwner()) {
            if (cmd.equals("/start")) {
                roles.add(chatId, name, Role.OWNER);
                log.info("Zalo - chu phong: {} ({})", name, chatId);
                sendText(chatId, "👑 Bạn là chủ phòng.\n\n" + help(Role.OWNER));
            } else {
                sendText(chatId, "Phòng chưa có chủ. Gõ /start để đăng ký làm chủ phòng.");
            }
            return;
        }

        // Nguoi la: gui yeu cau tham gia
        if (me.isEmpty()) {
            if (cmd.equals("/start")) {
                RoleService.Member m = roles.add(chatId, name, Role.PENDING);
                sendText(chatId, "📨 Đã gửi yêu cầu tới chủ phòng. Vui lòng chờ duyệt.");
                notifyOwner(String.format("""
                        🔔 %s (số %d) muốn tham gia.
                        /cap %d xem - cho xem số liệu
                        /cap %d quanly - cho điều khiển
                        /thuhoi %d - từ chối""", name, m.no(), m.no(), m.no(), m.no()));
            } else {
                sendText(chatId, "Bạn chưa có quyền. Gõ /start để gửi yêu cầu tới chủ phòng.");
            }
            return;
        }

        Role role = me.get().role();

        if (role == Role.PENDING) {
            sendText(chatId, "⏳ Yêu cầu của bạn đang chờ chủ phòng duyệt.");
            return;
        }

        if (cmd.equals("/start") || cmd.equals("/help") || cmd.equals("/menu")) {
            sendText(chatId, "Smart Room Bot 🏠 — quyền của bạn: " + role.label() + "\n\n" + help(role));
            return;
        }

        if (cmd.equals("/quyen")) {
            sendText(chatId, "Quyền của bạn: " + role.label());
            return;
        }

        // Lenh phan quyen: chi chu phong
        if (cmd.equals("/danhsach") || cmd.equals("/cap") || cmd.equals("/thuhoi")) {
            if (role != Role.OWNER) {
                sendText(chatId, "⛔ Chỉ chủ phòng mới dùng được lệnh này.");
                return;
            }
            handleRoleCommand(chatId, cmd, text);
            return;
        }

        // Lenh thiet bi
        if (!CommandService.isDeviceCommand(cmd)) {
            sendText(chatId, "Không hiểu lệnh. Gõ 0 để xem menu.");
            return;
        }
        if (!role.canControl() && !CommandService.isReadOnly(cmd)) {
            sendText(chatId, "⛔ Bạn chỉ có quyền xem.\n\n" + help(role));
            return;
        }
        reply(chatId, commands.handle(text));
    }

    private void handleRoleCommand(String chatId, String cmd, String text) {
        switch (cmd) {
            case "/danhsach" -> {
                StringBuilder sb = new StringBuilder("👥 Người dùng:\n");
                for (RoleService.Member m : roles.all()) {
                    sb.append(String.format("%d. %s — %s%n", m.no(), m.name(), m.role().label()));
                }
                sendText(chatId, sb.toString().trim());
            }
            case "/cap" -> {
                Integer no = parseNo(CommandService.argOf(text, 1));
                String level = CommandService.argOf(text, 2);
                Role newRole = level == null ? null : switch (level.toLowerCase()) {
                    case "xem" -> Role.VIEWER;
                    case "quanly" -> Role.ADMIN;
                    default -> null;
                };
                if (no == null || newRole == null) {
                    sendText(chatId, "Cách dùng: /cap <số> xem  hoặc  /cap <số> quanly\nXem số: /danhsach");
                    return;
                }
                Optional<RoleService.Member> m = roles.setRole(no, newRole);
                if (m.isEmpty()) {
                    sendText(chatId, "Không tìm thấy người số " + no + " (hoặc đó là chủ phòng).");
                    return;
                }
                sendText(chatId, "✅ Đã cấp quyền " + newRole.label() + " cho " + m.get().name() + ".");
                sendText(m.get().id(), "🎉 Bạn đã được cấp quyền " + newRole.label() + ".\n\n" + help(newRole));
            }
            case "/thuhoi" -> {
                Integer no = parseNo(CommandService.argOf(text, 1));
                if (no == null) {
                    sendText(chatId, "Cách dùng: /thuhoi <số>\nXem số: /danhsach");
                    return;
                }
                Optional<RoleService.Member> m = roles.remove(no);
                if (m.isEmpty()) {
                    sendText(chatId, "Không tìm thấy người số " + no + " (hoặc đó là chủ phòng).");
                    return;
                }
                sendText(chatId, "🗑 Đã thu hồi quyền của " + m.get().name() + ".");
                sendText(m.get().id(), "Quyền truy cập của bạn đã bị thu hồi.");
            }
            default -> { }
        }
    }

    private static Integer parseNo(String s) {
        try {
            return s == null ? null : Integer.parseInt(s.replace("#", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String help(Role role) {
        String h = HELP_VIEWER;
        if (role.canControl()) h += HELP_CONTROL;
        if (role == Role.OWNER) h += HELP_OWNER;
        return h + HELP_FOOTER;
    }

    // ===================== GUI TIN =====================

    /** Canh bao tu dong: gui cho chu phong va quan ly. */
    @EventListener
    public void onNotice(Notice n) {
        if (!enabled) return;
        for (String id : roles.idsWith(Role::receivesAlerts)) {
            sendText(id, n.text());
        }
    }

    private void notifyOwner(String text) {
        for (String id : roles.idsWith(r -> r == Role.OWNER)) {
            sendText(id, text);
        }
    }

    private void reply(String chatId, CommandService.Reply r) {
        if (r.photoUrl() != null) {
            Map<String, Object> body = new HashMap<>();
            body.put("chat_id", chatId);
            body.put("photo", r.photoUrl());
            body.put("caption", r.text());
            JsonNode res = call("sendPhoto", body);
            if (res != null && res.path("ok").asBoolean()) return;
            sendText(chatId, r.text() + "\n" + r.photoUrl());   // gui anh loi -> gui link
        } else {
            sendText(chatId, r.text());
        }
    }

    private void sendText(String chatId, String text) {
        String t = text.length() > MAX_LEN ? text.substring(0, MAX_LEN) : text;
        JsonNode res = call("sendMessage", Map.of("chat_id", chatId, "text", t));
        if (res != null && !res.path("ok").asBoolean()) {
            log.warn("Zalo sendMessage loi: {}", res.path("description").asText());
        }
    }

    /** Goi API Zalo, doc JSON ke ca khi HTTP bao loi (408, 401...). */
    private JsonNode call(String method, Map<String, ?> body) {
        try {
            return http.post()
                    .uri("/" + method)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .exchange((req, res) -> json.readTree(res.getBody()));
        } catch (Exception e) {
            log.warn("Zalo loi goi {}: {}", method, e.getMessage());
            return null;
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
