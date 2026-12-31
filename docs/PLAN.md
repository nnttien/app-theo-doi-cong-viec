# Nhịp: kế hoạch phát triển app lịch và nhắc việc Android

Tài liệu này dành cho Claude Code. Làm theo từng giai đoạn ở mục 12, không làm trước giai đoạn sau. "Nhịp" là tên tạm.

- Giao diện chuẩn: `docs/ui-mockup.html` và `docs/ui-mockup.png`
- Âm thanh có sẵn: `docs/sounds/*.ogg`, sinh bằng `docs/gen_sounds.py`
- Máy đích: Redmi 13C, màn 6,74 inch, 720×1600, tối đa 90 Hz, chip Helio G85, RAM 4 đến 8 GB, xuất xưởng với Android 13 / MIUI 14 (có thể đã lên HyperOS)
- Ngôn ngữ giao diện: tiếng Việt. Tên trong code: tiếng Anh.

## 1. Mục tiêu

Người dùng là sinh viên hay quên deadline. App phải giúp họ:

1. Gõ một câu tiếng Việt là có lịch.
2. Xem lịch theo ngày, 3 ngày, tuần, tháng như Google Calendar.
3. Nhận thông báo đúng giờ, kể cả khi app đã đóng hoặc máy vừa khởi động lại.
4. Chia 24 giờ hợp lý, xếp thời gian làm trước deadline.
5. Phân việc theo hạng mục, có màu riêng.
6. Đếm giờ tập trung có cây lớn dần và tiếng nền (mục 15).

**Thước đo thành công:** dùng thật 7 ngày trên Redmi 13C, không mất nhắc nào; thêm một việc mất dưới 10 giây.

**Không làm trong v1:** tài khoản, máy chủ, đồng bộ, chia sẻ lịch, chat AI, nhập giọng nói, đọc ảnh thời khóa biểu, bản iPhone.

## 2. Nguyên tắc bắt buộc

1. **Local hoàn toàn.** Không khai báo quyền `INTERNET`. Không analytics, crash reporting hay font tải lúc chạy.
2. **Không tự đoán ngày.** Câu thiếu hoặc mơ hồ thì hỏi lại. Luôn có bước xem trước khi lưu.
3. **Không âm thầm đổi lịch.** Mọi đề xuất xếp lịch phải được người dùng đồng ý.
4. **Không báo thành công giả.** Nếu quyền thông báo đang tắt, nói rõ rằng việc đã lưu nhưng sẽ không được nhắc.
5. **Logic lõi tách khỏi Android.** Parser, lặp lịch, planner và tính giờ nhắc là Kotlin thuần, có unit test.

## 3. Công nghệ

| Phần | Lựa chọn | Lý do |
|---|---|---|
| Ngôn ngữ | Kotlin | App Android gốc, kiểm soát alarm tốt |
| UI | Jetpack Compose, Material 3 | Làm lịch tùy biến dễ hơn View |
| Dữ liệu | Room (SQLite) | Có migration và truy vấn theo khoảng ngày |
| Cài đặt | DataStore Preferences | Cho giá trị đơn lẻ |
| Nhắc | AlarmManager | Báo khi app đóng và khi máy ngủ |
| Việc nền | WorkManager | Rà lại alarm mỗi ngày |
| Âm thanh | Media3 ExoPlayer và MediaSessionService | Lặp file liền mạch, phát tiếp khi tắt màn hình |
| Thời gian | `java.time` | Có sẵn từ API 26 |
| Sao lưu | Storage Access Framework, kotlinx.serialization | Người dùng tự chọn nơi lưu, không cần quyền bộ nhớ |
| DI | Constructor injection và một `AppContainer` | App nhỏ, chưa cần Hilt |

- `minSdk 26`. `compileSdk` và `targetSdk` lấy bản ổn định mới nhất mà AGP đang dùng hỗ trợ.
- Tra phiên bản ổn định hiện hành khi khởi tạo và ghim trong `gradle/libs.versions.toml`. Không dùng alpha hoặc beta.
- Bản release bật R8 và resource shrinking.
- `android:allowBackup="false"`, kèm data extraction rules loại trừ toàn bộ, để dữ liệu không lên cloud qua sao lưu hệ thống.

### Cấu trúc

```
app/src/main/java/vn/nhip/app/
  core/                 Kotlin thuần, không import android.*
    model/              Event, Task, Session, Occurrence, Category
    parser/             Normalizer, Tokenizer, DateRules, TimeRules, SentenceParser
    recurrence/         OccurrenceExpander
    planner/            FreeSlotFinder, Planner, RiskCalculator
    reminder/           ReminderCalculator
    focus/              FocusTimer, GrowthStage
  data/                 Room, DataStore, repository, sao lưu
  notify/               AlarmScheduler, receiver, channel, NotificationHealth
  audio/                SoundPlaybackService, SoundCatalog, UserSoundImporter
  ui/
    theme/              Color, Type, Shape, Motion
    component/          DayStrip, EventBlock, QuickAddBar, DeadlineCard...
    today/ calendar/ quickadd/ focus/ garden/ deadline/ summary/ settings/ onboarding/
```

Luồng dữ liệu: `Composable -> ViewModel (StateFlow<UiState>) -> Repository -> Room`. Sau mỗi thay đổi lịch, repository gọi `AlarmScheduler.sync()`.

## 4. Mô hình dữ liệu

Lưu ngày và giờ địa phương, không lưu mỗi timestamp UTC. Đổi múi giờ thì "21:00" vẫn là 21:00.

| Bảng | Trường chính |
|---|---|
| `category` | id, name, colorKey, keywords, weeklyGoalMinutes?, sortOrder, archived |
| `event` | id, title, categoryId, kind (`FIXED`, `ROUTINE`), startDate, startTime?, durationMin, allDay, freq (`NONE`, `DAILY`, `WEEKLY`), byDays (bitmask), untilDate?, reminderOffsets, note, rawInput, createdAt, updatedAt |
| `event_exception` | id, eventId, originalDate, status (`CANCELLED`, `MOVED`), newDate?, newStartTime?, newDurationMin? |
| `occurrence_state` | eventId, date, state (`DONE`, `SKIPPED`). Khóa chính (eventId, date) |
| `task` | id, title, categoryId, dueDate, dueTime, estimateMin?, priority (1 đến 3), minSessionMin, status (`OPEN`, `DONE`, `DROPPED`), reminderOffsets, note, rawInput |
| `session` | id, taskId, date, startTime, durationMin, status (`PLANNED`, `DONE`, `MISSED`), locked |
| `focus_session` | id, taskId?, sessionId?, eventId?, categoryId, title, startedAt, endedAt?, mode (`COUNTDOWN`, `COUNT_UP`), plannedMin?, focusedMs, status (`RUNNING`, `PAUSED`, `COMPLETED`, `ENDED_EARLY`), soundId? |
| `user_sound` | id, name, fileName, durationMs, addedAt |
| `scheduled_alarm` | requestCode, stableKey (unique), fireAtEpochMs, type, refType, refId, refDate?, state (`PENDING`, `FIRED`, `MISSED`) |

Quy tắc:

- Buổi lặp là một dòng `event`, chỉ bung ra khi hiển thị một khoảng ngày. Không tạo sẵn hàng trăm dòng.
- Sửa hoặc xóa buổi lặp phải hỏi: "Chỉ buổi này", "Buổi này và các buổi sau", "Tất cả".
- "Buổi này và các buổi sau": đặt `untilDate` của chuỗi cũ là ngày hôm trước rồi tạo chuỗi mới, trong cùng transaction.
- Buổi qua nửa đêm (23:00 đến 06:00) là một bản ghi, `durationMin = 420`, UI vẽ ở cả hai ngày.
- Tiến độ task tính khi đọc, không lưu trùng và không đếm hai lần: phiên có `focus_session` gắn vào thì lấy số phút tập trung thật; phiên `DONE` không có thì lấy `durationMin`; cộng thêm phút tập trung gắn thẳng với task.
- Mỗi lần đổi schema phải có migration và test. Cấm `fallbackToDestructiveMigration`.

### Hạng mục mặc định

| Tên | colorKey | Từ khóa gợi ý |
|---|---|---|
| Lịch học trên trường | `school` | lên lớp, tiết, giảng đường, thi, kiểm tra |
| Tự học | `study` | học, ôn, đọc, luyện, tiếng anh, ielts |
| Bài tập và dự án | `project` | nộp, tiểu luận, bài tập, slide, thuyết trình, báo cáo |
| Công việc | `work` | làm thêm, ca, họp, thực tập, phỏng vấn |
| Sức khỏe | `health` | ngủ, ăn, gym, chạy, tập, khám |
| Cá nhân | `personal` | gia đình, bạn, sinh nhật, đi chơi, dọn |

Nhiều hạng mục cùng khớp thì chọn từ khóa dài nhất. Bằng nhau thì theo thứ tự bảng. Khi người dùng sửa hạng mục, nhớ cặp "tên việc đã chuẩn hóa -> hạng mục" và ưu tiên cặp này lần sau.

## 5. Bộ đọc câu tiếng Việt

```kotlin
fun parse(input: String, now: LocalDateTime, prefs: ParserPrefs): ParseResult

sealed interface ParseResult {
  data class Ready(val draft: Draft, val spans: List<Span>, val warnings: List<Warning>) : ParseResult
  data class NeedsInput(val partial: Draft, val missing: Set<Field>, val question: String) : ParseResult
}
```

`spans` là vị trí các đoạn đã hiểu trong câu gốc, dùng để tô màu ngay khi gõ.

### Các bước

1. **Chuẩn hóa:** Unicode NFC, chữ thường, gộp khoảng trắng, đổi `–`, `—`, `->`, `→` về một token. Tạo thêm bản bỏ dấu để so khớp (`đ` thành `d`). Giữ ánh xạ vị trí về câu gốc.
2. **Tách token:** giờ, thời lượng, ngày, thứ, lặp, từ nối.
3. **Nhận dạng cụm dài trước:** khoảng ngày trước ngày đơn, khoảng giờ trước giờ đơn.
4. **Phần còn lại là tên việc:** bỏ từ nối ở hai đầu, giữ dấu và cách viết gốc, viết hoa chữ đầu.
5. **Phân loại:** có "nộp", "hạn", "deadline", "trước ngày" thì là `Task`; còn lại là `Event`.

### Mẫu cần hỗ trợ

| Nhóm | Ví dụ |
|---|---|
| Giờ | `21h`, `21h30`, `21:30`, `21g`, `7h rưỡi`, `9h kém 15`, `9h tối`, `2h chiều` |
| Khoảng giờ | `21h-22h`, `từ 21h đến 22h`, `7h tới 9h30` |
| Thời lượng | `30p`, `30 phút`, `2 tiếng`, `1 tiếng rưỡi`, `1h30p` khi đứng sau "trong" hoặc "cần" |
| Ngày | `6/1`, `06/01/2027`, `6-1-2027`, `ngày 6 tháng 1`, `hôm nay`, `mai`, `mốt`, `ngày kia` |
| Khoảng ngày | `6/1 -> 9/1`, `từ 6/1 đến 9/1`, `6-9/1` |
| Danh sách ngày | `5/1, 7/1 và 9/1` |
| Thứ | `thứ 2`, `t2`, `thứ hai`, `cn`, `chủ nhật`, `thứ 2, 4, 6`, `thứ 6 tuần sau` |
| Lặp | `mỗi ngày`, `hằng ngày`, `hàng tuần`, `mỗi thứ 3`, `đến 30/5` |

### Quy tắc khi mơ hồ

- `6/1` luôn là ngày 6 tháng 1.
- Thiếu năm: chọn lần gần nhất chưa qua. Khoảng ngày còn chứa hôm nay thì giữ khoảng hiện tại (gõ 31/12: `28/12 -> 3/1` là 28/12/2026 đến 3/1/2027).
- Ngày kết thúc nhỏ hơn ngày bắt đầu do qua năm: cộng một năm cho ngày kết thúc.
- `thứ 6` là thứ Sáu gần nhất chưa qua, tính cả hôm nay nếu giờ chưa qua. `tuần sau` là tuần kế tiếp, bắt đầu từ thứ Hai.
- Giờ không kèm buổi hiểu theo 24 giờ. `sáng`, `trưa`, `chiều`, `tối`, `đêm` điều chỉnh giờ 1 đến 12; `12h đêm` là 00:00 của ngày kế tiếp.
- Có giờ bắt đầu, thiếu kết thúc: mặc định 60 phút và hiện "Thời lượng mặc định 1 giờ".
- Kết thúc nhỏ hơn bắt đầu: hiểu là qua nửa đêm. Nếu dài hơn 12 giờ thì hỏi lại.
- Có khoảng ngày và giờ: lặp mỗi ngày trong khoảng, tính cả hai đầu.
- Nhiều thứ mà không có "tuần này" hay ngày kết thúc: lặp hằng tuần, kèm cảnh báo "Lặp không có ngày kết thúc".
- Ngày không tồn tại như `30/2`: hỏi lại.
- Thiếu ngày: `NeedsInput`, trừ khi có "mỗi ngày" hoặc thứ trong tuần.
- Deadline thiếu giờ: mặc định 23:59 và hiện rõ giá trị này.

### Bộ test tối thiểu

Cố định `now = 2026-12-31T10:00` (thứ Năm).

| Câu | Kết quả mong đợi |
|---|---|
| `học tiếng anh từ 21h-22h, từ ngày 6/1 -> 9/1` | Event, DAILY, 21:00 đến 22:00, 2027-01-06 đến 2027-01-09, 4 buổi |
| `hoc tieng anh tu 21h-22h, tu ngay 6/1 -> 9/1` | Như trên, tên giữ không dấu |
| `học giải tích 7h-9h30 thứ 2, 4 hàng tuần đến 30/5` | WEEKLY thứ Hai và thứ Tư, bắt đầu 2027-01-04, buổi cuối 2027-05-26, 42 buổi |
| `nộp tiểu luận 23h59 ngày 15/1, cần 6 tiếng` | Task, hạn 2027-01-15 23:59, ước lượng 360 phút |
| `mai 14h họp nhóm` | 2027-01-01, 14:00 đến 15:00, có cảnh báo thời lượng mặc định |
| `họp 2h chiều thứ 6` | 2027-01-01, 14:00 đến 15:00 |
| `họp 9h thứ 6 tuần sau` | 2027-01-08, 09:00 đến 10:00 |
| `ôn thi 20h-22h 5/1, 7/1 và 9/1` | 3 event riêng |
| `ngủ 23h-6h mỗi ngày` | ROUTINE, DAILY, 420 phút, qua nửa đêm |
| `sinh nhật Lan 14/2` | Cả ngày 2027-02-14 |
| `đọc sách 30 phút mỗi ngày` | NeedsInput: thiếu giờ, gợi ý 3 khung trống |
| `họp nhóm 14h` | NeedsInput: thiếu ngày |
| `học 30/2 lúc 9h` | NeedsInput: ngày không tồn tại |
| chuỗi rỗng, chỉ emoji, 500 ký tự | Không crash |

Thêm biến thể có dấu, không dấu, viết hoa và thừa khoảng trắng cho mỗi nhóm. Parser phải chạy dưới 20 ms mỗi câu trên máy đích.

## 6. Quy hoạch 24 giờ

### Đầu vào

- Giờ cố định: ngủ, ăn, đi lại (khai báo lúc mở app lần đầu) và các event.
- Task còn mở có `estimateMin`. Task thiếu ước lượng thì nhắc người dùng điền, không tự đoán.
- Tùy chọn: khung giờ tập trung ưa thích, tối đa phút làm task mỗi ngày (mặc định 240), thời gian trống tối thiểu (mặc định 120).

### Thuật toán

Tham lam theo hạn sớm nhất, tất định: cùng đầu vào luôn ra cùng kết quả.

1. Tính khe trống từ hiện tại đến hạn xa nhất, tối đa 30 ngày. Trừ giờ cố định, event, session `locked` và 10 phút đệm hai bên mỗi event. Bỏ khe ngắn hơn 25 phút.
2. Hạn nội bộ = hạn thật trừ 24 giờ. Nếu còn dưới 48 giờ thì trừ 3 giờ. Không đặt hạn nội bộ về quá khứ.
3. Sắp task theo hạn nội bộ, rồi độ ưu tiên, rồi phút còn lại giảm dần, rồi id.
4. Chia task thành phiên 50 phút, nghỉ 10 phút. Phần dư dưới 25 phút gộp vào phiên cuối.
5. Rải phiên đều trên các ngày còn lại. Trong ngày, ưu tiên khung giờ tập trung, rồi giờ sớm hơn.
6. Tôn trọng trần mỗi ngày và thời gian trống tối thiểu.
7. Không đủ chỗ: trả về số phút thiếu của từng task, không xếp đè.

```kotlin
data class PlanProposal(
  val add: List<Session>, val move: List<SessionMove>, val remove: List<SessionId>,
  val shortfall: Map<TaskId, Int>
)
```

UI hiện phần thay đổi so với lịch cũ, có "Áp dụng" và "Bỏ qua". Session người dùng tự kéo sẽ thành `locked`.

### Nguy cơ trễ

`cần = estimate - đã làm`, `có = tổng phút xếp được trước hạn thật`.

| Mức | Điều kiện |
|---|---|
| Đúng tiến độ | có ≥ cần × 1,25 |
| Sát giờ | cần ≤ có < cần × 1,25 |
| Nguy cơ trễ | có < cần |

Session đã qua giờ mà chưa đánh dấu: tối hôm đó hỏi "Đã làm chưa?". Trả lời chưa thì chuyển `MISSED` và đề xuất chỗ mới.

### Test bắt buộc

Không chồng giờ ngủ hoặc event; không vượt hạn; không vượt trần ngày; session `locked` giữ nguyên; thiếu giờ báo đúng số phút; event qua nửa đêm chiếm đúng cả hai ngày; chạy hai lần ra cùng kết quả.

## 7. Thông báo

Đây là phần rủi ro nhất, nên làm ở giai đoạn 0.

### Quyền trong manifest

```xml
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.USE_EXACT_ALARM" />
<uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
<uses-permission android:name="android.permission.VIBRATE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
```

App lịch thuộc nhóm được dùng `USE_EXACT_ALARM`: https://developer.android.com/about/versions/14/changes/schedule-exact-alarms. Vẫn phải gọi `canScheduleExactAlarms()` trước khi đặt.

Khi kiểm tra APK, xem **merged manifest** để chắc chắn thư viện không kéo thêm quyền `INTERNET`.

### Đặt alarm

- Buổi học, session, tổng quan ngày: `setExactAndAllowWhileIdle(RTC_WAKEUP, ...)`.
- Nhắc deadline trước 1 ngày và 3 giờ: `setAlarmClock(...)`, vì đây là loại ít bị hoãn nhất.
- Android giới hạn tần suất `setExactAndAllowWhileIdle` khi máy ngủ sâu. Các nhắc cùng một phút phải gộp vào một alarm.
- Chỉ đặt alarm cho 14 ngày tới, tối đa 100 cái, ưu tiên cái gần nhất.
- `sync()` chạy được nhiều lần không sinh trùng: tính danh sách mong muốn, so với `scheduled_alarm` theo `stableKey`, hủy cái thừa, đặt cái thiếu.
- Gọi `sync()` sau khi: đổi dữ liệu, alarm nổ, mở app, khởi động máy, đổi giờ hoặc múi giờ, cập nhật app, và mỗi ngày qua WorkManager.
- `PendingIntent` dùng `FLAG_IMMUTABLE` và `requestCode` ổn định lấy từ bảng.
- Receiver dùng `goAsync()`. Trước khi hiện, đọc lại dữ liệu; việc đã xóa, đã xong hoặc đã dời thì không báo.
- Nhắc bị lỡ lúc máy tắt: gộp thành một thông báo "Bạn đã lỡ N nhắc".

### Lịch nhắc và kênh

| Kênh | Mặc định | Mức |
|---|---|---|
| Deadline | Trước 7 ngày, 3 ngày, 1 ngày, 3 giờ | High |
| Buổi học và cuộc hẹn | Trước 15 phút | High |
| Phiên làm việc | Đúng giờ | Default |
| Tổng quan ngày | 07:00 | Default |
| Rà soát tối | 21:30, chỉ khi còn việc chưa đánh dấu | Low |
| Hết giờ tập trung | Đúng lúc hết giờ hoặc hết nghỉ | High |
| Đang tập trung | Hiện liên tục khi đang đếm | Low |

Nút trên thông báo: **Xong**, **Hoãn 10 phút**. Riêng phiên làm việc có thêm **Bắt đầu tập trung**. Chạm thân thông báo mở đúng việc đó. Mốc đã qua lúc tạo việc thì bỏ, không báo dồn. Nhắc trùng giữa event đang có mặt và tổng quan ngày là chấp nhận được.

### Riêng cho Xiaomi

Màn hình **Kiểm tra thông báo** gồm:

1. Trạng thái quyền thông báo, alarm chính xác, từng kênh.
2. Hướng dẫn bật **Tự khởi chạy**, vì app không đọc được trạng thái này một cách tin cậy. Thử mở màn hình của MIUI bằng intent trong `try/catch`; lỗi thì mở trang thông tin app.
3. Hướng dẫn chọn Tiết kiệm pin: **Không hạn chế**.
4. Nút **Thử sau 1 phút**: đặt alarm thật, yêu cầu tắt màn hình và chờ.
5. Nhật ký 20 nhắc gần nhất: giờ hẹn, giờ nổ, độ trễ.

Tham khảo https://dontkillmyapp.com/xiaomi. Nếu người dùng bấm "Buộc dừng" trong Cài đặt, Android hủy alarm đến khi mở lại app; ghi rõ điều này trong hướng dẫn.

## 8. Thiết kế giao diện

### Hướng đi

Nền trung tính lạnh, chữ và nút chính màu mực đậm, **màu chỉ dành cho hạng mục**. Nhờ vậy lịch là thứ rực rỡ nhất màn hình. Đỏ chỉ dùng cho nguy cơ trễ và vạch giờ hiện tại.

Điểm nhận diện là **Dải ngày**: thanh ngang 24 giờ ở đầu màn Hôm nay, mỗi việc là một mảng màu đúng tỉ lệ thời gian, có vạch hiện tại. Chỉ dùng một lần ở màn này.

Quy tắc hiển thị số liệu:

- Tiêu đề nói thẳng kết luận: "Còn 3 việc hôm nay", "1 việc có nguy cơ trễ".
- Số luôn có đơn vị và mốc so sánh: "Đã làm 2 trên 6 giờ".
- Thanh thời gian bắt đầu từ 0 và đúng tỉ lệ.
- Viền liền là lịch đã chốt; **viền đứt là phiên app xếp**.
- Không dùng màu làm tín hiệu duy nhất, luôn kèm chữ.

### Font

| Vai trò | Font | Lý do |
|---|---|---|
| Tiêu đề, số lớn, cột giờ | Bricolage Grotesque | Có cá tính, đủ dấu tiếng Việt, có chữ số đều cột (`tnum`) |
| Nội dung, nút, nhãn | Be Vietnam Pro | Thiết kế cho tiếng Việt, dấu rõ ở cỡ nhỏ |

Be Vietnam Pro **không có** `tnum`, nên mọi cột giờ thẳng hàng phải dùng Bricolage với `fontFeatureSettings = "tnum"`.

Tải TTF từ `github.com/google/fonts`, thư mục `ofl/bevietnampro` và `ofl/bricolagegrotesque`, đóng gói vào `res/font`, kèm file `OFL.txt`. Đổi tên file theo quy tắc resource của Android.

| Style | Font | Cỡ/dòng (sp) | Độ đậm |
|---|---|---|---|
| display | Bricolage | 30/36 | 700 |
| title | Bricolage | 18/24 | 600 |
| number | Bricolage, tnum | 32/32 | 700 |
| time | Bricolage, tnum | 13/16 | 600 |
| body | Be Vietnam Pro | 14/20 | 400 |
| bodyStrong | Be Vietnam Pro | 14/20 | 600 |
| label | Be Vietnam Pro | 12/16 | 500 |
| gridLabel | Be Vietnam Pro | 11/14 | 600, chỉ trong lưới tuần |

### Màu

| Token | Sáng | Tối |
|---|---|---|
| background | `#EEF1F6` | `#0E1220` |
| surface | `#FFFFFF` | `#191F31` |
| ink (chữ, nút chính) | `#141A2E` | `#EEF1F8` |
| onInk | `#FFFFFF` | `#141A2E` |
| muted | `#59627A` | `#A3ACC2` |
| line | `#DCE1EA` | `#2C344A` |
| danger | `#C92A3B` | `#FF8088` |

Mỗi hạng mục có ba màu: đậm / nền khối / chữ trên nền khối.

| colorKey | Sáng | Tối |
|---|---|---|
| school | `#2F62E0` / `#E3EBFF` / `#1B3F9C` | `#7DA2FF` / `#22315C` / `#D3DFFF` |
| study | `#8145D6` / `#F0E7FE` / `#5A2AA0` | `#B78CFA` / `#382A58` / `#E8DBFF` |
| project | `#D9680B` / `#FFECD9` / `#8A3F00` | `#FFA45C` / `#4A2E17` / `#FFE0C4` |
| work | `#0B827E` / `#DAF3F1` / `#075551` | `#4FC9C3` / `#153F40` / `#C5F3F0` |
| health | `#5E8F1B` / `#EAF4D9` / `#3D5F0C` | `#A5D45E` / `#2F3F1A` / `#DFF3BF` |
| personal | `#D03F86` / `#FDE6F0` / `#8E1F56` | `#FF85B9` / `#4B2237` / `#FFD6E7` |

Chữ trên nền khối đều đạt tương phản tối thiểu 6,5:1. Màu đậm chỉ dùng cho mảng và thanh, không dùng cho chữ nhỏ. Tắt dynamic color để giữ nhận diện. Chỉ gọi màu qua theme, không viết mã hex trong màn hình.

### Hình khối, khoảng cách, chuyển động

- Lưới 4 dp. Lề màn hình 16 dp. Bo góc: khối lưới 6, khối danh sách 12, thẻ 16, sheet 24.
- Không đổ bóng, tách lớp bằng nền và khoảng trống.
- Vùng chạm tối thiểu 48 dp.
- Chuyển động 150 đến 250 ms, chỉ cho: mở sheet, khối mới xuất hiện trong lịch, kéo thả. Tôn trọng cài đặt tắt hoạt ảnh.
- Icon nét tròn 24 dp, một bộ duy nhất.

### Màn hình

Thanh dưới có 5 mục: Hôm nay, Lịch, Tập trung, Deadline, Tổng kết. Nhãn 11 sp, không cắt chữ ở cỡ chữ 1,3 lần.

**Hôm nay**
- Ngày, câu kết luận, Dải ngày, deadline gần nhất, danh sách Tiếp theo.
- Vuốt khối sang phải để đánh dấu xong, có Hoàn tác. Có nút tương đương cho người không vuốt được.

**Lịch**
- Chuyển Ngày, 3 ngày, Tuần, Tháng. Mặc định 3 ngày vì dễ đọc trên màn 360 dp; nhớ lựa chọn cuối.
- Vuốt ngang đổi khoảng ngày. Mở ra tự cuộn đến giờ hiện tại.
- Chạm khối để xem, giữ khối để kéo đổi giờ theo bước 15 phút, chạm ô trống để thêm.
- Việc trùng giờ chia cột. Trong chế độ Tuần, quá 2 việc thì hiện "+N".
- Tháng: mỗi ngày tối đa 3 vạch màu, chạm mở ngày đó.

**Thêm việc (bottom sheet)**
- Ô nhập tự mở bàn phím, tô màu phần đã hiểu khi gõ (debounce 150 ms).
- Dưới ô là bản xem trước: tên, hạng mục, giờ, ngày có thứ và năm, lặp, nhắc, trùng lịch. Chạm từng dòng để sửa.
- Nút ghi rõ kết quả: "Lưu 4 buổi". Lưu xong hiện "Đã lưu 4 buổi" và "Hoàn tác".

**Tập trung, Tiếng nền, Khu vườn:** xem mục 15.

**Deadline**
- Nguy cơ trễ ở trên cùng kèm "Xếp lại lịch" và "Giảm khối lượng", tiếp theo là Đúng tiến độ, cuối cùng là Đã xong (thu gọn).

**Tổng kết**
- Thanh ngang số giờ mỗi hạng mục trong tuần, có vạch mục tiêu nếu đã đặt. Kèm số việc xong và số lần trễ. Không dùng biểu đồ tròn.

**Cài đặt**
- Hạng mục, giờ cố định, giờ nhắc, Kiểm tra thông báo, sao lưu và khôi phục, giao diện sáng/tối.

**Mở app lần đầu (3 bước, bỏ qua được)**
1. Giờ ngủ và giờ ăn.
2. Quyền thông báo, giải thích trước khi hỏi, rồi Kiểm tra thông báo.
3. Gõ thử một câu.

### Trạng thái bắt buộc

| Trạng thái | Hiển thị |
|---|---|
| Đang tải | Khung xương nếu quá 200 ms |
| Hôm nay trống | "Hôm nay chưa có việc nào", nút thêm việc |
| Không có deadline | "Chưa có deadline nào", ví dụ câu mẫu |
| Chưa hiểu câu | Giữ nguyên chữ đã gõ, hỏi đúng phần còn thiếu |
| Quyền thông báo tắt | Dải cảnh báo cố định ở Hôm nay, nút "Bật thông báo" |
| Lưu lỗi | "Chưa lưu được. Thử lại", không mất nội dung |
| File sao lưu hỏng | Nói rõ file không đọc được, dữ liệu hiện tại không đổi |

### Tiếp cận và hiệu năng

- Dùng được ở cỡ chữ hệ thống 1,3 lần; TalkBack đọc đủ "Học tiếng Anh, 21 giờ đến 22 giờ, Tự học".
- Trên Redmi 13C, bản release: mở nguội dưới 2 giây, cuộn lịch tuần không giật thấy rõ. Tính bố cục khối ngoài composition, dùng `key` ổn định, thêm Baseline Profile ở giai đoạn 6.

## 9. Sao lưu và khôi phục

- Xuất một file `.json` có `schemaVersion`, thời điểm xuất và toàn bộ bảng, trừ `scheduled_alarm`. File âm thanh tự thêm không nằm trong bản sao lưu; khi khôi phục, tiếng nào thiếu file thì hiện "Cần thêm lại file".
- Khôi phục: đọc và kiểm tra toàn bộ trước, cho xem tóm tắt, hỏi xác nhận, rồi thay trong một transaction. Lỗi thì giữ dữ liệu cũ. Xong gọi `sync()`.
- Nhắc sao lưu mỗi tuần bằng một dòng trong Hôm nay, không dùng thông báo đẩy.
- Xuất thêm `.ics` là việc của v2.

## 10. Build và cài lên máy

Người dùng có thể không có máy tính riêng, nên APK phải build được trên GitHub Actions.

1. Workflow chạy khi push: unit test, lint, `assembleDebug`.
2. Workflow chạy khi tạo tag `v*`: `assembleRelease`, ký và đính APK vào GitHub Release.
3. Khóa ký cố định, lưu trong GitHub Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. **Không commit keystore hoặc mật khẩu.**
4. Dùng cùng một khóa cho mọi bản. Đổi khóa thì phải gỡ app mới cài được bản mới, và gỡ app là mất dữ liệu.
5. `versionCode` tăng ở mỗi bản.
6. Repo để chế độ private.

Người dùng mở trang Release trên điện thoại, tải APK, cho phép "Cài đặt ứng dụng không rõ nguồn gốc" cho trình duyệt, rồi cài. Người dùng phải tự giữ một bản keystore và mật khẩu ở nơi an toàn.

## 11. Kiểm thử

| Loại | Phạm vi |
|---|---|
| Unit | Parser, lặp lịch, planner, giờ nhắc, tính nguy cơ, đồng hồ tập trung |
| Room | Migration, sửa một buổi hoặc cả chuỗi, sao lưu rồi khôi phục ra dữ liệu giống nhau |
| UI Compose | Thêm việc từ câu mẫu, trạng thái trống, quyền bị tắt |
| Ảnh chụp | 4 màn chính, sáng và tối, cỡ chữ 1,0 và 1,3 |

### Kiểm tra tay trên Redmi 13C

- [ ] Đóng app khỏi màn hình đa nhiệm, khóa máy: nhắc đến trong vòng 1 phút.
- [ ] Để máy yên qua đêm, không sạc: nhắc 07:00 đến đúng.
- [ ] Khởi động lại máy, không mở app: nhắc vẫn đến.
- [ ] Bật chế độ máy bay: nhắc vẫn đến.
- [ ] Đổi giờ rồi trả lại: không sinh nhắc trùng.
- [ ] Xóa hoặc dời việc: nhắc cũ không nổ.
- [ ] Cài bản mới đè bản cũ: dữ liệu và nhắc còn nguyên.
- [ ] Bấm Hoãn 10 phút: báo lại đúng một lần.
- [ ] Tập trung 50 phút, tắt màn hình, có tiếng mưa: tiếng không ngắt, hết giờ báo đúng.
- [ ] Tập trung không bật tiếng, tắt màn hình: hết giờ vẫn báo đúng.
- [ ] Có cuộc gọi khi đang phát: tiếng dừng, đồng hồ vẫn đếm, gọi xong tiếng phát lại.
- [ ] Rút tai nghe: tiếng dừng, không phát ra loa.

## 12. Giai đoạn

Kết thúc mỗi giai đoạn: test xanh, có APK, cập nhật `docs/PROGRESS.md`, rồi **dừng để người dùng thử trên máy thật**.

### Giai đoạn 0: chứng minh thông báo chạy được
- Khởi tạo dự án, CI, khóa ký, APK cài được.
- Một màn hình: xin quyền, thử sau 1 phút, đặt nhắc sau 8 giờ, nhật ký độ trễ, receiver khởi động lại.
- **Đạt khi:** qua 4 mục đầu của danh sách kiểm tra tay. Không đạt thì dừng và đánh giá lại, chưa làm tiếp.

### Giai đoạn 1: lõi
- Model, Room, parser, bung lịch lặp, toàn bộ unit test ở mục 5.
- **Đạt khi:** mọi câu mẫu ra đúng.

### Giai đoạn 2: dùng được hằng ngày
- Theme, font, Hôm nay, Lịch (Ngày, 3 ngày, Tuần, Tháng), Thêm việc, sửa, xóa, hạng mục, sao lưu.
- **Đạt khi:** giao diện khớp mockup ở sáng và tối; câu mẫu tạo đúng 4 buổi; tắt mở app dữ liệu còn nguyên.

### Giai đoạn 3: nhắc và deadline
- `AlarmScheduler` hoàn chỉnh, các kênh, nút Xong và Hoãn, màn Deadline, Kiểm tra thông báo, mở app lần đầu.
- **Đạt khi:** qua toàn bộ danh sách kiểm tra tay.

### Giai đoạn 4: tập trung
- Đồng hồ, cây, khu vườn, tiếng nền, thêm tiếng từ máy, nối với tiến độ deadline (mục 15).
- **Đạt khi:** test ở mục 15 xanh và qua 4 mục tập trung trong danh sách kiểm tra tay.

### Giai đoạn 5: quy hoạch 24 giờ
- Khai báo giờ cố định, planner, xem trước thay đổi, dời phiên bị lỡ, cảnh báo nguy cơ trễ.
- **Đạt khi:** test ở mục 6 xanh; người dùng dùng thật 7 ngày.

### Giai đoạn 6: hoàn thiện
- Tổng kết, tiếp cận, Baseline Profile, rà trạng thái lỗi, bản v1.0.

## 13. CLAUDE.md cho repo

```markdown
# Nhịp
App lịch và nhắc việc Android, chạy local. Đọc docs/PLAN.md trước khi code.

- Chỉ làm giai đoạn hiện tại trong docs/PROGRESS.md. Xong thì dừng để tôi thử.
- Không thêm quyền INTERNET, analytics hay dịch vụ mạng.
- Package core/ không import android.*
- Đổi parser, lặp lịch, planner hoặc giờ nhắc: viết test trước.
- Đổi schema Room: bắt buộc migration và test.
- Mọi đường ghi dữ liệu lịch phải gọi AlarmScheduler.sync().
- Màu, font, khoảng cách lấy từ ui/theme. So với docs/ui-mockup.png.
- Chuỗi giao diện nằm trong strings.xml, tiếng Việt có dấu.
- Không commit keystore, mật khẩu hay token.
- Kế hoạch mâu thuẫn hoặc không khả thi: hỏi, đừng tự đổi phạm vi.

Kiểm tra trước khi báo xong: ./gradlew test lint assembleDebug
```

## 14. Prompt mở đầu

```text
Đọc docs/PLAN.md và xem docs/ui-mockup.png. Tạo CLAUDE.md theo mục 13 và
docs/PROGRESS.md. Sau đó chỉ làm Giai đoạn 0.

Trước khi code, nêu ngắn gọn: phiên bản công cụ sẽ dùng, các file sẽ tạo,
và điểm nào trong kế hoạch bạn thấy sai hoặc rủi ro.

Khi xong: chạy test, cho tôi link APK, hướng dẫn từng bước tạo GitHub
Secrets và cài lên Redmi 13C, kèm danh sách cần thử. Rồi dừng lại.
```

Prompt cho các giai đoạn sau:

```text
Giai đoạn N đã thử xong trên máy. Kết quả: <dán kết quả hoặc lỗi>.
Sửa lỗi trước nếu có, rồi làm Giai đoạn N+1 theo docs/PLAN.md và dừng lại.
```

## 15. Tập trung, cây và tiếng nền

### Luồng chính

1. Bắt đầu từ: nút trên một việc ở Hôm nay, thông báo của phiên làm việc, hoặc tab Tập trung.
2. Chọn thời lượng: 25 phút (nghỉ 5), 50 phút (nghỉ 10, mặc định), tự chọn 5 đến 180 phút, hoặc đếm tăng.
3. Màn hình đếm giờ: tên việc, vòng tiến độ, cây đang lớn, giờ còn lại, tiếng nền, "Dừng", "Tạm dừng".
4. Hết giờ: rung và báo, cây nở hoa, hỏi "Nghỉ 10 phút" hoặc "Làm tiếp". Không tự chạy phiên mới.

Phiên gắn với việc nào thì thời gian thật cộng vào tiến độ deadline của việc đó. Không gắn thì chọn hạng mục.

### Cây

- Mỗi hạng mục là một loài hoa khác số cánh và dáng cánh, lấy màu của hạng mục. Hình trong mockup là chuẩn, vẽ bằng Compose Canvas, không dùng ảnh.
- Năm giai đoạn theo tiến độ: hạt (0%), mầm (từ 10%), cây con (từ 35%), nụ (từ 75%), nở hoa (100%). Chuyển giai đoạn trong 400 ms, còn lại đứng yên để không gây xao nhãng và đỡ pin.
- Đếm tăng: lấy mốc 25 phút cho bông nhỏ, 50 phút cho bông lớn.
- **Dừng sớm không làm cây chết.** Từ 10 phút trở lên thì giữ cây ở giai đoạn đã đạt và vẫn tính giờ. Dưới 10 phút vẫn tính giờ nhưng không trồng vào vườn.
- Rời app hoặc tắt màn hình vẫn đếm bình thường, vì người dùng có thể đang đọc tài liệu trên máy.
- Tùy chọn "Nghiêm túc" (mặc định tắt): chuyển sang app khác quá 15 giây thì tạm dừng và báo. Tắt màn hình không tính là rời app. App không xin quyền theo dõi ứng dụng khác.
- Khu vườn: 7 cột theo ngày, mỗi phiên một cây, xem lại được tuần trước. Tiêu đề là tổng giờ, bên dưới là giờ theo hạng mục. Quá 3 cây một ngày thì hiện "+N".

### Đồng hồ

- Tính từ mốc thời gian đã lưu, không cộng dồn mỗi giây. Dùng `elapsedRealtime` khi máy đang chạy và lưu thêm giờ thực để khôi phục sau khi khởi động lại.
- Lưu trạng thái vào Room lúc bắt đầu, tạm dừng, tiếp tục, kết thúc. App bị đóng rồi mở lại phải tiếp đúng số phút.
- Hết giờ báo bằng `setAlarmClock`, đặt qua `AlarmScheduler`. Tạm dừng thì hủy, tiếp tục thì đặt lại.
- Mỗi lúc chỉ có một phiên chạy. Phiên quên tắt kiểu đếm tăng: hỏi lại sau 3 giờ.
- Máy khởi động lại giữa phiên: chuyển sang tạm dừng và hỏi, không tự tính thời gian máy tắt.
- Nhắc deadline vẫn đến trong lúc tập trung.

### Tiếng nền

File có sẵn trong `docs/sounds/`, chép vào `res/raw/`:

| File | Tên hiển thị | Độ dài vòng lặp |
|---|---|---|
| `white_noise.ogg` | Ồn trắng | 30 giây |
| `pink_noise.ogg` | Ồn hồng | 30 giây |
| `brown_noise.ogg` | Ồn nâu | 30 giây |
| `rain.ogg` | Tiếng mưa | 40 giây |
| `ocean.ogg` | Sóng biển | 60 giây |
| `wind.ogg` | Gió | 60 giây |
| `fan.ogg` | Quạt | 30 giây |

Các file này được tạo bằng thuật toán, không lấy từ bản thu nào nên không vướng bản quyền. Độ lớn đã cân bằng ngang nhau và điểm nối liền mạch.

- Phát bằng ExoPlayer với `REPEAT_MODE_ONE`. Không dùng `MediaPlayer.isLooping`, dễ có khoảng ngắt.
- `SoundPlaybackService` là foreground service loại `mediaPlayback`, chỉ chạy khi đang có tiếng. Tham khảo https://developer.android.com/develop/background-work/services/fgs/service-types. Đếm giờ không tiếng thì chỉ cần alarm và thông báo.
- Tăng dần 1 giây khi bật, giảm dần 2 giây khi hết giờ. Âm lượng riêng của app, nhớ tiếng và mức lần cuối.
- Xử lý audio focus và `ACTION_AUDIO_BECOMING_NOISY`: có cuộc gọi hoặc rút tai nghe thì dừng tiếng, đồng hồ vẫn đếm.
- Nghe thử được mà không cần bắt đầu phiên. Có hẹn tắt 15, 30, 60 phút khi dùng riêng tiếng nền.
- Nếu Media3 kéo thêm quyền mạng, gỡ bằng `tools:node="remove"` và kiểm tra lại merged manifest.

### Cập nhật kho tiếng

1. **Người dùng tự thêm:** "Thêm tiếng từ máy" mở trình chọn file, nhận MP3, M4A, OGG, WAV, tối đa 50 MB. Kiểm tra phát được rồi chép vào bộ nhớ riêng của app. Đổi tên và xóa được. Đang phát mà bị xóa thì chuyển về Ồn trắng.
2. **Thêm qua bản cập nhật:** danh sách khai báo ở một chỗ duy nhất, `SoundCatalog`. Thêm một tiếng chỉ cần thêm file vào `res/raw` và một dòng khai báo. `id` không đổi giữa các bản.

App không tự tải tiếng từ mạng, vì không có quyền `INTERNET`.

### Test bắt buộc

- Tạm dừng nhiều lần: `focusedMs` đúng, không tính lúc dừng.
- App bị đóng giữa phiên rồi mở lại: thời gian còn lại đúng.
- Đổi giờ hệ thống giữa phiên: thời gian còn lại không nhảy.
- Ranh giới các giai đoạn cây: 9%, 10%, 34%, 35%, 74%, 75%, 99%, 100%.
- Phiên 50 phút gắn session đã `DONE`: tiến độ task tăng 50 phút, không phải 100.
- Phiên qua nửa đêm: tính cho ngày bắt đầu.
- File âm thanh hỏng hoặc sai định dạng: báo rõ, không thêm vào danh sách.

### Prompt nếu dự án đã bắt đầu

```text
docs/PLAN.md, docs/ui-mockup.* và docs/sounds/ vừa cập nhật: thêm mục 15
(tập trung, cây, tiếng nền), thêm giai đoạn 4 và dời các giai đoạn sau.
Đọc lại, so với code hiện có, cập nhật docs/PROGRESS.md và liệt kê phần
phải sửa. Nếu schema Room đã có dữ liệu thì viết migration.
Chưa code phần mới, tiếp tục giai đoạn đang dở.
```
