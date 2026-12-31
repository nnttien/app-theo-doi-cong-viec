# Tiến độ

Người dùng yêu cầu làm luôn cả app thay vì dừng sau từng giai đoạn, nên giai đoạn 0 đến 5 và phần Tổng kết của giai đoạn 6 được viết trong một lượt (31/12/2026). **Chưa giai đoạn nào được nghiệm thu trên máy thật.** Bước tiếp theo là chạy danh sách kiểm tra tay ở mục 11 của PLAN.md trên Redmi 13C.

## Khác với kế hoạch

- Tên app là **Deadline!**, applicationId `vn.deadline.app`.
- Thêm theo dõi việc nhỏ (không có trong kế hoạch gốc), nằm ở tab Deadline:
  - **Ngày**: việc nhỏ trong ngày, chia "Có khung giờ" và "Không có khung giờ", việc quá hạn dời được sang hôm nay.
  - **Tuần**: việc làm lúc nào trong tuần cũng được, cùng các việc đến hạn từng ngày.
  - **Dự án**: có ngày bắt đầu và hạn cuối (mặc định 30 ngày), chia thành việc nhỏ có hạn riêng, so tỉ lệ xong với thời gian đã qua.
  - Dữ liệu: bảng `project`; bảng `task` thêm `projectId`, `track`, `slotDate`, `slotMin`, `slotLen`, và `dueMin` được để trống.
- Bảng `scheduled_alarm` lưu theo phút cần báo, nội dung đọc lại lúc nổ. Hoãn 10 phút nằm ở bảng `snooze`.
- Hạn không có giờ thì các mốc nhắc theo ngày báo lúc 8:00 sáng.
- Chuỗi giao diện viết thẳng trong Kotlin, chưa tách sang `strings.xml`.
- Entity Room nằm ở `core/Model.kt` (dùng annotation của room-common, không import android.*).
- Không có Gradle wrapper: CI cài Gradle 9.6.0.
- Mỗi lần đẩy lên `main` là phát hành một bản, không cần tạo tag.

## Chưa làm

- Baseline Profile, đo mở nguội và độ mượt trên máy thật.
- Test migration: mới có schema bản 1 nên chưa cần, bắt buộc khi lên bản 2.
- Test ảnh chụp chỉ để xem bằng mắt (nhánh `anh-chup`), chưa so tự động.

## Đã kiểm tra tự động

Test lõi, lint và test trên máy ảo Android 13 (gồm báo đúng giờ, tiếng nền, sao lưu, bản release qua R8) đều qua ngày 31/12/2026. Khóa ký đọc từ secret `KEYSTORE_BASE64` và `KEYSTORE_PASSWORD`.
