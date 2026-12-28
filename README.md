# Smart Room Server

Spring Boot đứng giữa ESP32 và bot Zalo, có phân quyền người dùng.

```
ESP32 ──MQTT──► broker.hivemq.com ──MQTT──► Spring Boot ──HTTPS──► Zalo Bot API
      ◄──────── lenh/led ◄──────────────────           ◄────────── /batden
```

## Chạy

1. Mở thư mục này bằng IntelliJ (Open → chọn `pom.xml` → Open as Project). Cần Java 17+.
2. Sửa `src/main/resources/application.properties`: `room.prefix` = chuỗi `MA` trong code ESP32, `zalo.token` = token bot Zalo.
   Không đẩy file này lên GitHub khi đã điền token thật.
3. Chạy `SmartRoomApplication`.
4. Nhắn `/start` cho bot trên Zalo → người đầu tiên thành **chủ phòng**.

## Phân quyền

| Quyền | Xem số liệu | Điều khiển | Nhận cảnh báo | Cấp quyền |
|---|---|---|---|---|
| Chủ phòng | ✅ | ✅ | ✅ | ✅ |
| Quản lý | ✅ | ✅ | ✅ | ❌ |
| Người xem | ✅ | ❌ | ❌ | ❌ |
| Chờ duyệt | ❌ | ❌ | ❌ | ❌ |

Người mới nhắn `/start` → chủ phòng nhận thông báo kèm số thứ tự → duyệt bằng `/cap <số> xem` hoặc `/cap <số> quanly`.
Danh sách lưu ở `roles.json`, chạy lại server không mất.

## Lệnh

| Lệnh | Ai dùng được | Tác dụng |
|---|---|---|
| `/trangthai` | Tất cả | Nhiệt độ, độ ẩm, ánh sáng |
| `/bieudo` | Tất cả | Biểu đồ nhiệt độ (tối đa 1 giờ gần nhất) |
| `/batden`, `/tatden` | Chủ, quản lý | Bật tắt đèn |
| `/hengio 10` | Chủ, quản lý | Bật đèn, tự tắt sau 10 phút |
| `/nguong 30` | Chủ, quản lý | Đổi ngưỡng cảnh báo |
| `/danhsach` | Chủ | Danh sách người dùng |
| `/cap <số> xem` / `quanly` | Chủ | Cấp quyền |
| `/thuhoi <số>` | Chủ | Thu hồi quyền / từ chối |
| `/help`, `/quyen` | Tất cả | Trợ giúp, xem quyền của mình |

Gõ có hoặc không có dấu `/` đều được.

## Cảnh báo tự động (gửi chủ phòng và quản lý)

- Nhiệt độ vượt ngưỡng → báo 1 lần; báo lại khi đã xuống dưới ngưỡng − 1°C (hysteresis)
- Thiết bị im lặng quá 30 giây → báo mất kết nối; có dữ liệu lại → báo hoạt động lại

## Cấu trúc

| File | Vai trò |
|---|---|
| `MqttService` | Kết nối broker, nghe `prefix/#`, gửi lệnh xuống ESP32 |
| `RoomState` | Số liệu mới nhất + lịch sử 1 giờ trong RAM |
| `CommandService` | Thực hiện lệnh thiết bị |
| `Role`, `RoleService` | Định nghĩa quyền, lưu người dùng ra `roles.json` |
| `ZaloBot` | Nhận/gửi tin Zalo, kiểm tra quyền trước khi chạy lệnh |
| `AlertService`, `Notice` | Cảnh báo tự động qua sự kiện |
| `StateController` | REST API: `GET /api/state`, `POST /api/led/{true/false}` |
