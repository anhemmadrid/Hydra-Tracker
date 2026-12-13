# Hydra Tracker · Android app

Kotlin + Jetpack Compose. Các lần ghi được lưu bằng **Room** trên máy, cài đặt nằm trong SharedPreferences. Phần **Người nhà** (mốc 2) dùng Supabase: đăng nhập ẩn danh theo thiết bị, mọi thao tác đi qua RPC trong `../supabase/migrations`.

## APK có sẵn

`../apk/HydraTracker.apk` là bản release (ký bằng khóa debug), đã nối Supabase cloud (project `hydra-tracker`, vùng Singapore), nên phần Người nhà dùng được ở mọi nơi có Internet. Project dùng gói Free: nếu 7 ngày không có ai dùng, Supabase tạm dừng project, khi đó vào dashboard bấm **Restore**.

Lời nhắc từ người nhà: không dùng dịch vụ push. Khi app mở, lời nhắc đến trong vài giây. Khi app đóng, máy tự kiểm tra mỗi 5 phút (Doze có thể giãn ra khoảng 9 phút). Lời nhắc hẹn giờ đến đúng phút nhờ quyền `USE_EXACT_ALARM`.

## Build APK

Cần JDK 17+ và Android SDK (`sdk.dir` trong `local.properties`).

```sh
./gradlew :app:testDebugUnitTest      # kiểm tra quy tắc ml ↔ ly, giọng đọc, chúc mừng
./gradlew :app:assembleRelease        # → app/build/outputs/apk/release/app-release.apk
```

Bản release được ký bằng khóa debug để cài thẳng khi nộp. Cần đổi sang keystore riêng trước khi lên Play Store.

## Nối máy chủ người nhà

Thêm vào `local.properties` (file không commit):

```properties
supabase.url=https://<project>.supabase.co
supabase.anonKey=<anon key>
```

Chuẩn bị project Supabase:

1. Tạo project và bật **Authentication → Sign In / Providers → Anonymous sign-ins**.
2. Chạy `npx supabase link --project-ref <ref>` rồi `npx supabase db push` từ thư mục gốc repo.

Khi chưa có hai dòng trên, app vẫn ghi và xem lịch sử bình thường. Màn hình người nhà báo chưa cấu hình máy chủ.

Thử trên máy tính: chạy `npx supabase start` ở thư mục gốc. Dùng `supabase.url=http://10.0.2.2:55321` cho emulator. Chỉ bản debug được gọi http.
