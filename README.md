cd d:\fitshoes
.\run.bat




cd d:\fitshoes
.\test.bat


# Chạy dự án trên máy mới

## Bước 1: Cài phần mềm (một lần)

| Phần mềm | Ghi chú | Kiểm tra sau khi cài |
|---|---|---|
| **JDK 21** (17 trở lên đều được) | Ví dụ Microsoft OpenJDK hoặc Eclipse Temurin | `java -version` |
| **Maven 3.9+** | Tải bản zip tại maven.apache.org, giải nén (ví dụ `C:\maven`), thêm `C:\maven\bin` vào biến môi trường **PATH** | `mvn -v` |
| **MySQL 8** | Tải MySQL Installer tại dev.mysql.com, ghi nhớ mật khẩu `root` đặt lúc cài | |

Kiểm tra trong một cửa sổ terminal **mới mở** sau khi cài (cửa sổ cũ chưa nhận PATH mới).

## Bước 2: Chép dự án

- Chép cả thư mục `fitshoes` sang máy mới, ví dụ `D:\fitshoes`. **Bỏ thư mục `target`** (kết quả build, sẽ được tạo lại).
- **Ảnh sản phẩm:**
  - Ảnh của 8 sản phẩm mẫu nằm sẵn trong `src\main\resources\static\images\products` và được đóng gói vào file jar → máy mới tự có, không cần làm gì.
  - Ảnh do admin **tải lên** qua trang quản trị (và ảnh đại diện người dùng) nằm ở thư mục `uploads` → nhớ chép cả thư mục `uploads` nếu muốn giữ.
  - Dữ liệu trong MySQL (tài khoản, đơn hàng, sản phẩm admin thêm) không nằm trong thư mục dự án. Máy mới bắt đầu với CSDL trống + 8 sản phẩm mẫu có ảnh. Muốn mang dữ liệu cũ sang thì xuất/nhập CSDL `fitshoes` bằng `mysqldump`.
- Tài liệu kiểm thử Word (`D:\Huong_dan_kiem_thu_FitShoes.docx`, `D:\Kiem_thu_hop_trang_FitShoes.docx`) không thuộc dự án, chép riêng nếu cần.

## Bước 3: Cấu hình file `.env`

Trong thư mục dự án, mở `.env` (hoặc chép `.env.example` thành `.env`) và sửa:

```
DB_HOST=localhost
DB_PORT=3306
DB_USERNAME=root
DB_PASSWORD=<mật khẩu root MySQL của máy mới>
JWT_SECRET=<chuỗi ngẫu nhiên, tối thiểu 32 ký tự>
ADMIN_EMAIL=admin@fitshoes.local
```

Tạo `JWT_SECRET` bằng PowerShell rồi dán kết quả vào:

```powershell
[Convert]::ToBase64String((1..48 | ForEach-Object { Get-Random -Maximum 256 }) -as [byte[]])
```

Không cần tự tạo database: lần chạy đầu ứng dụng tự tạo database `fitshoes`, các bảng và 8 sản phẩm mẫu.
Không commit / gửi file `.env` cho người khác (chứa mật khẩu).

## Bước 4: Chạy dự án (terminal VS Code)

```powershell
cd D:\fitshoes
.\run.bat
```

- Lần đầu script tự build (cần mạng để Maven tải thư viện, mất vài phút); các lần sau chạy ngay.
- Mở http://localhost:8081 · kiểm tra http://localhost:8081/api/health phải trả về `"database":"UP"`.
- Tài khoản quản trị: vào *Đăng ký* bằng đúng email trong `ADMIN_EMAIL`.
- Sau khi sửa code: `.\run.bat build`. Dừng web: `Ctrl+C`.

## Bước 5: Chạy test (terminal VS Code)

```powershell
cd D:\fitshoes
.\test.bat                          # toàn bộ 225 ca
.\test.bat OrderServiceTest         # một lớp
.\test.bat "OrderServiceTest#ao*"   # một nhóm ca theo tên
```

Test **không cần MySQL** và không cần bật web. Kết quả in ra: bảng theo từng lớp test, danh sách ca lỗi kèm lý do (nếu có), độ phủ mã theo package và dòng **KẾT LUẬN: ĐẠT / KHÔNG ĐẠT**.
Báo cáo độ phủ chi tiết: mở `target\site\jacoco\index.html` bằng trình duyệt.

## Lỗi thường gặp

| Hiện tượng | Cách xử lý |
|---|---|
| `'mvn' is not recognized` | Maven chưa có trong PATH – thêm lại rồi **mở terminal mới** |
| `run.bat` báo "Chua co file .env" | Làm lại Bước 3 |
| `database: DOWN` / `Access denied for user` | Sai `DB_PASSWORD`/`DB_PORT` trong `.env`, hoặc MySQL chưa chạy (kiểm tra dịch vụ `MySQL80` trong *Services*) |
| Ứng dụng tắt ngay, báo `JWT_SECRET` | `JWT_SECRET` trống hoặc ngắn hơn 32 ký tự |
| Báo trùng cổng 8081 | Có chương trình khác dùng cổng – thêm `PORT=8082` vào `.env` |
| VS Code báo đỏ trong file test nhưng `.\test.bat` vẫn đạt | `Ctrl+Shift+P` → **Java: Clean Java Language Server Workspace** |

`run.bat` và `test.bat` dùng được cho cả máy cũ lẫn máy mới: các thiết lập riêng của máy cũ (Maven trong `%USERPROFILE%\tools`, MySQL cổng 3307) được tự bỏ qua nếu không tìm thấy.
# kiemthu
