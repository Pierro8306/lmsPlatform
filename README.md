# LMS Platform (Backend)

Hệ thống quản lý học tập trực tuyến (Learning Management System) tích hợp **Online Judge (chấm code tự động qua Docker Sandbox)**, **AI Code Review**, **Trợ lý học tập AI (Chatbox)** và **Trích xuất câu hỏi trắc nghiệm từ PDF bằng AI**.

---

## Tính năng chính

### 1. Xác thực & Bảo mật (Authentication & Security)
- **JWT Stateless (HS512):** Hỗ trợ cặp Access Token và Refresh Token, kèm cơ chế `tokenVersion` để vô hiệu hóa toàn bộ phiên cũ khi đổi mật khẩu hoặc đăng xuất tất cả thiết bị (`logout-all`).
- **Token Blacklist:** Sử dụng Guava Cache để thu hồi token ngay lập tức khi đăng xuất trên thiết bị hiện tại.
- **Chống Brute-force:** Giới hạn số lần đăng nhập sai theo `(username + IP)` (5 lần/15 phút) và theo `IP` (50 lần/15 phút).
- **Quên / Đặt lại mật khẩu:** Gửi email bất đồng bộ (`@Async`) với token băm SHA-256 dùng một lần, có thời hạn và cooldown chống spam.
- **Ẩn ID (ID Obfuscation):** Mã hóa toàn bộ ID trả về client bằng Hashids.
- **Mã hóa dữ liệu:** Hỗ trợ mã hóa AES-256-GCM (`CryptoUtil` & `StringCryptoConverter`).

### 2. Quản lý Người dùng & Nhóm (Admin)
- Tạo, cập nhật, xóa tài khoản và lọc theo vai trò (`ADMIN`, `STUDENT`).
- Quản lý nhóm học viên (`UserGroup`) để phân quyền truy cập khóa học, bài tập, dự án và bài thi.

### 3. Quản lý Khóa học & Bài giảng (Learning)
- **Admin:** Tạo/sửa/xóa khóa học và bài học, gắn/gỡ bài học khỏi khóa học, tải video bài giảng (`mp4`, `webm`, `m4v`, `ogv`) và tài liệu đính kèm (`pdf`, ảnh, Office...) lên Cloud Storage chuẩn S3.
- **Student:** Xem danh sách khóa học theo nhóm, theo dõi tiến độ học tập (`%` hoàn thành), đánh dấu/hủy đánh dấu hoàn thành từng bài học.

### 4. Hệ thống Chấm code tự động & AI Code Review (Online Judge)
- **Docker Sandbox:** Biên dịch và chạy code học viên trong container cô lập (tắt mạng `--network none`, hạ quyền `nobody` qua `setpriv`, giới hạn CPU, RAM, PIDs, kích thước file output, tự động dọn container zombie định kỳ).
- **Ngôn ngữ hỗ trợ:** C++ (`gcc:14`), Python (`python:3.9-alpine`), Java (`eclipse-temurin:21-jdk`).
- **Chế độ chấm (Checker Mode):** `WHITESPACE`, `TOKEN` (hỗ trợ sai số số thực `epsilon`), `STRICT`.
- **Trạng thái kết quả (Verdict):** `AC`, `WA`, `TLE`, `MLE`, `RTE`, `OLE`, `CE`, `SE`.
- **AI Code Review:** Pipeline kết hợp phân tích tĩnh (Static Analyzer) và LLM (Gemini) để thẩm định lỗi, lọc false positive, đưa ra gợi ý cải thiện và lưu cache kết quả vào DB (`AnalysisCache`).

### 5. Bài kiểm tra trắc nghiệm (Quiz)
- **Admin:** Tạo/sửa/xóa bài thi, quản lý câu hỏi/đáp án, **trích xuất câu hỏi tự động từ file PDF bằng AI**, xem bảng điểm.
- **Student:** Làm bài thi với đồng hồ đếm ngược và hạn chót do server quản lý, giới hạn số lần làm bài (`maxAttempts`), tự động ẩn đáp án đúng cho đến khi bài thi đóng.

### 6. Bài tập Dự án (Project)
- **Admin:** Giao bài tập dự án theo nhóm với hạn nộp, xem danh sách bài nộp, chấm điểm (thang 10) và nhận xét.
- **Student:** Nộp đường dẫn repository GitHub (`https://github.com/<user>/<repo>`), xem điểm và nhận xét.

### 7. Thông báo & Sự kiện (Communication)
- **Admin:** Quản lý thông báo, sự kiện và xem danh sách thành viên tham gia.
- **Student:** Xem thông báo/sự kiện, đăng ký tham gia hoặc rời khỏi sự kiện.

### 8. Trợ lý học tập AI (Chatbox)
- Quản lý nhiều phiên hội thoại (tạo, đổi tên, xóa, xem lịch sử), tự động đặt tiêu đề phiên theo tin nhắn đầu tiên.
- Kiểm soát giới hạn tốc độ gửi tin (rate limit), số lượng tin nhắn mỗi phiên và giới hạn luồng gọi LLM đồng thời.

---

## Công nghệ sử dụng

- **Framework:** Spring Boot (Web, Data JPA, Security, Validation, Mail, Scheduling, Async)
- **AI Integration:** Spring AI (`ChatClient`, Gemini)
- **Code Execution Sandbox:** Docker CLI
- **Cloud Storage:** AWS SDK v2 (S3-compatible)
- **Security & Crypto:** Nimbus JOSE + JWT, BCrypt, Hashids, Guava Cache
- **Utilities:** MapStruct, Lombok, Jackson

---

## Yêu cầu hệ thống

- **Java:** JDK 21+
- **Docker:** Docker Engine đang chạy (bắt buộc cho tính năng chấm code Online Judge)
- **Database:** SQL Server (hoặc RDBMS tương thích JPA/Hibernate)
- **Cloud Storage (tùy chọn):** S3 / MinIO / Cloudflare R2 (cho upload video & tài liệu)
- **SMTP Server (tùy chọn):** Cho tính năng gửi email đặt lại mật khẩu

---

## Cấu hình biến môi trường

Tạo hoặc cấu hình các biến môi trường sau trước khi khởi chạy ứng dụng:

```env
# --- Bảo mật (Bắt buộc) ---
APP_SIGNER_KEY=your_secret_key_at_least_64_bytes_long_for_hs512_signing
APP_ENCRYPTION_KEY=base64_encoded_32_byte_aes_256_key
HASHIDS_SALT=your_hashids_salt

# --- Khởi tạo tài khoản mặc định (Chỉ dùng lần đầu, tối thiểu 8 ký tự) ---
APP_SEED_ADMIN_PASSWORD=AdminPassword123
APP_SEED_STUDENT_PASSWORD=StudentPassword123

# --- Frontend ---
APP_FRONTEND_URL=http://localhost:5173

# --- Cloud Storage (S3-compatible) ---
CLOUD_STORAGE_ENDPOINT=[https://s3.example.com](https://s3.example.com)
CLOUD_STORAGE_BUCKET=lms-bucket
CLOUD_STORAGE_REGION=us-east-1
CLOUD_STORAGE_ACCESS_KEY=your_access_key
CLOUD_STORAGE_SECRET_KEY=your_secret_key
CLOUD_STORAGE_PATH_STYLE=false
CLOUD_STORAGE_URL=[https://cdn.example.com](https://cdn.example.com)

# --- Online Judge ---
JUDGE_WORKERS=2
JUDGE_INSTANCE_ID=default
APP_JUDGE_CLEANUP_INTERVAL_MS=300000

# --- AI (Code Review & Chatbox) ---
CODEREVIEW_LLM_MODEL=gemini-2.5-flash
CODEREVIEW_LLM_CONCURRENCY=3
CHATBOX_LLM_CONCURRENCY=4
CHATBOX_HISTORY_MAX_MESSAGES=20
CHATBOX_SESSION_MAX_MESSAGES=200
CHATBOX_RATE_LIMIT_PER_MINUTE=20
