# Deadline!
App lịch, nhắc việc và theo dõi dự án cho Android, chạy local. Đọc docs/PLAN.md (tên cũ trong đó là "Nhịp") và docs/PROGRESS.md trước khi code.

- Không thêm quyền INTERNET, analytics hay dịch vụ mạng. CI chặn APK có quyền mạng.
- Package core/ không import android.*
- Đổi parser, lặp lịch, planner, theo dõi hoặc giờ nhắc: viết test trước.
- Đổi schema Room: bắt buộc migration và test. Schema từng bản nằm ở app/schemas.
- Mọi đường ghi dữ liệu lịch đi qua Repo.write để gọi AlarmScheduler.sync().
- Màu, font, bo góc lấy từ ui/Theme.kt. So với docs/ui-mockup.png.
- Không commit keystore, mật khẩu hay token. Không đổi applicationId vn.deadline.app.
- Kế hoạch mâu thuẫn hoặc không khả thi: hỏi, đừng tự đổi phạm vi.

Máy này không cài Android SDK: build và test chạy trên GitHub Actions khi đẩy lên main.
Lệnh tương đương: gradle testDebugUnitTest lintDebug assembleDebug
