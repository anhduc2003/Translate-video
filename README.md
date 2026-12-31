# ViDub — Translate Video

Ứng dụng Android viết bằng **Kotlin + Jetpack Compose** giúp tự động dịch phụ đề trong video sang **tiếng Việt** và **lồng tiếng** hoàn toàn tự động, xuất thành video MP4 hoàn chỉnh.

Chỉ cần chọn một video, ứng dụng sẽ tự động:

1. Đọc phụ đề có sẵn trong video (SRT/ASS/WebVTT/mov_text…) hoặc nhận dạng giọng nói nếu video không có phụ đề.
2. Dịch toàn bộ phụ đề sang tiếng Việt.
3. Tạo giọng đọc tiếng Việt cho từng câu, tự động căn tốc độ để khớp thời gian.
4. Ghép giọng lồng tiếng với âm thanh gốc, ghi phụ đề và xuất video MP4.
5. Lưu video vào `Movies/TranslateVideo` và cho phép phát, chia sẻ ngay trong ứng dụng.

## Tính năng

- **Tự động 100%**: không cần chỉnh sửa thủ công từng câu phụ đề.
- **Ưu tiên phụ đề có sẵn**: tự động trích xuất track phụ đề văn bản trong video (kể cả phụ đề tiếng Việt — khi đó bỏ qua bước dịch).
- **Nhận dạng giọng nói ngoại tuyến**: dùng Vosk với mô hình nhỏ cho tiếng Anh, Việt, Trung, Nhật, Hàn, Pháp, Đức, Tây Ban Nha; mô hình được tải tự động lần đầu.
- **Nhận dạng giọng nói bằng AI**: tùy chọn Whisper tương thích OpenAI, tự động chia nhỏ audio dài và hỗ trợ mọi ngôn ngữ Whisper hỗ trợ.
- **Dịch trên thiết bị**: ML Kit Translate (hoạt động ngoại tuyến sau lần tải mô hình đầu tiên).
- **Dịch bằng AI**: tùy chọn API chat completions tương thích OpenAI, dịch theo lô, giữ ngữ cảnh và định dạng JSON.
- **Lồng tiếng**: giọng tiếng Việt của Android TTS hoặc giọng AI tương thích OpenAI; tự động tăng tốc độ đọc cho câu quá dài và cắt gọn theo khung thời gian để không chồng tiếng.
- **Trộn âm thanh**: giữ âm gốc ở mức nhỏ (mặc định 18%) làm nhạc nền hoặc thay thế hoàn toàn âm gốc.
- **Phụ đề linh hoạt**: ghi cứng vào video, track phụ đề mềm `mov_text`, cả hai, hoặc không xuất phụ đề; 3 cỡ chữ.
- **Xử lý nền**: foreground service + thông báo tiến độ, có thể hủy hoặc thử lại; tiếp tục chạy khi rời màn hình.
- **Lịch sử & thư viện**: lưu các video đã xử lý trong Room, xem lại, phát, chia sẻ hoặc xóa.
- **Chia sẻ từ ứng dụng khác**: nhận video qua `ACTION_SEND` / `ACTION_VIEW`.
- **Bảo mật**: API key được mã hóa bằng Android Keystore (AES-GCM), không lưu dạng văn bản thường; chỉ cho phép HTTP với localhost/10.0.2.2, còn lại bắt buộc HTTPS.

## Kiến trúc

```mermaid
flowchart LR
    A[Chọn video / Chia sẻ vào app] --> B[JobRepository\nRoom + lưu tệp]
    B --> C[ProcessingService\nForeground service]
    C --> D[VideoPipeline]
    D --> E[MediaEngine\nFFmpegKit]
    D --> F[Nhận dạng phụ đề\nPhụ đề nhúng → Vosk / Whisper AI]
    D --> G[Dịch\nML Kit / AI]
    D --> H[Lồng tiếng\nAndroid TTS / AI TTS]
    H --> I[DubMixer\nGhép WAV theo timeline]
    I --> J[FFmpegKit\nTrộn audio + phụ đề + MP4]
    J --> K[OutputPublisher\nMediaStore Movies/TranslateVideo]
    K --> L[Job hoàn tất\nPhát / Chia sẻ / Lịch sử]
```

### Luồng xử lý chi tiết

1. **Chuẩn bị**: video chọn qua SAF/content URI được sao chép vào bộ nhớ riêng của ứng dụng trước khi xử lý để FFmpeg đọc ổn định qua nhiều lệnh; sau đó `FFprobeKit` đọc thời lượng, codec video, audio và danh sách track phụ đề.
2. **Nhận dạng phụ đề**:
   - Có track phụ đề văn bản → trích xuất sang SRT bằng FFmpeg, parse SRT/VTT/ASS, chuẩn hóa thời gian, gộp/tách câu dài.
   - Không có phụ đề → trích xuất âm thanh 16 kHz mono. Chế độ ngoại tuyến dùng Vosk; chế độ AI dùng Whisper API (tự chia đoạn 10 phút nếu tệp MP3 > 24 MB).
3. **Dịch**: xác định ngôn ngữ nguồn (từ tag phụ đề, kết quả Whisper, hoặc ML Kit Language ID). Nếu đã là tiếng Việt thì bỏ qua. Ngược lại dùng ML Kit Translate hoặc AI theo lô 20 câu / 3000 ký tự.
4. **Lồng tiếng**: mỗi câu được tổng hợp thành WAV. `TtsRatePlanner` ước lượng và tăng tốc độ đọc (tối đa 2.0x) để vừa khung thời gian; nếu vẫn dài, `DubMixer` cắt mềm có fade-out để không chồng sang câu sau.
5. **Ghép âm thanh**: `DubMixer` ghi WAV 44.1 kHz mono theo timeline, chèn khoảng lặng và trộn từng đoạn giọng đọc.
6. **Xuất video**: `FfmpegCommandBuilder` tạo lệnh FFmpeg:
   - Trộn âm gốc + giọng lồng tiếng bằng `amix` + `alimiter`, hoặc thay thế âm gốc.
   - Ghi cứng phụ đề bằng `subtitles` + font Be Vietnam Pro (libass), hoặc mux track `mov_text`.
   - Video H.264/HEVC/MPEG-4 được copy khi không ghi cứng; trường hợp khác hoặc ghi cứng sẽ mã hóa bằng `libopenh264`.
   - Đầu ra MP4 có `+faststart`, metadata tiếng Việt cho audio/phụ đề.
7. **Lưu trữ**: sao chép MP4 vào MediaStore (`Movies/TranslateVideo`) trên Android 10+; Android 8–9 lưu vào thư mục Movies riêng của ứng dụng.

## Công nghệ sử dụng

| Thành phần | Công nghệ |
|---|---|
| Ngôn ngữ / UI | Kotlin 2.0, Jetpack Compose, Material 3, Navigation Compose |
| Kiến trúc | MVVM + Repository, StateFlow, Coroutines |
| Lưu trữ | Room (lịch sử job), DataStore (cài đặt), Android Keystore (API key) |
| Media | FFmpegKit maintained 8.1.9 (`dev.ffmpegkit-maintained:ffmpeg-kit-full`), Media3 ExoPlayer |
| Nhận dạng giọng nói | Vosk Android 0.3.75 (ngoại tuyến), Whisper API tương thích OpenAI (trực tuyến) |
| Dịch / OCR | ML Kit Translate 17.0.3 + Language ID 17.0.6 + Text Recognition 16.0.1, Chat Completions API (tùy chọn) |
| Giọng đọc | Android TextToSpeech (`vi-VN`), OpenAI-compatible `/audio/speech` (tùy chọn) |
| Mạng | OkHttp 4, Gson |
| Phông chữ | Be Vietnam Pro (OFL) — dùng cho UI và phụ đề ghi cứng |

## Cấu trúc mã nguồn

```
app/src/main/java/com/translatevideo/app/
├── MainActivity.kt / TranslateVideoApp.kt
├── data/
│   ├── db/                 Room entity, DAO, database
│   ├── di/                 AppContainer (manual DI)
│   ├── media/              OutputPublisher (MediaStore)
│   ├── prefs/              SettingsRepository, KeystoreSecretStore
│   └── repository/         JobRepository
├── domain/
│   ├── audio/              WavParser, DubMixer
│   ├── media/              FfmpegCommandBuilder
│   ├── model/              Job, Settings, SourceLanguage, PipelineStage…
│   ├── pipeline/           VideoPipeline, Engines, TranslationJsonParser, TtsRatePlanner
│   └── subtitle/           SubtitleParser/Writer, CueNormalizer, VoskSegmenter, WhisperResponseParser
├── engine/
│   ├── ffmpeg/             FfmpegMediaEngine (FFmpegKit)
│   ├── fonts/              FontManager
│   ├── network/            OpenAiClient
│   ├── stt/                VoskModelManager, VoskSpeechRecognizer
│   ├── translate/          MlKitTranslator, MlKitLanguageDetector, AiTranslator
│   ├── tts/                AndroidTtsEngine, CloudTtsEngine
│   └── util/               TaskExtensions
├── service/                ProcessingService, NotificationHelper
├── ui/                     AppRoot, theme, home, library, job, settings, components
└── util/                   Formatters
```

## Yêu cầu & build

- JDK 17+ (đã kiểm tra với JDK 21)
- Android SDK Platform 35, Build-Tools 35.0.0
- Android Gradle Plugin 8.7.3, Gradle 8.11.1 (đã có wrapper)

```bash
# Trỏ tới Android SDK (hoặc đặt biến môi trường ANDROID_HOME)
echo "sdk.dir=$HOME/android-sdk" > local.properties

./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk

./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

APK hỗ trợ `arm64-v8a` (điện thoại Android hiện đại) và `x86_64` (emulator). Native libraries đều được căn chỉnh 16 KB cho Android 15+.

## Cách sử dụng

1. Mở ứng dụng → nhấn **Chọn video** (hoặc chia sẻ video từ ứng dụng khác vào ViDub).
2. Ứng dụng tạo job và bắt đầu xử lý nền; màn hình job hiển thị tiến độ từng bước:
   - Chuẩn bị → Nhận dạng phụ đề → Dịch tiếng Việt → Lồng tiếng → Xuất video.
3. Khi hoàn tất, xem video ngay trong ứng dụng, xem phụ đề song ngữ, nhấn **Chia sẻ** hoặc mở từ thư viện.
4. Video được lưu tự động vào `Movies/TranslateVideo` (Android 10+).

### Chế độ ngoại tuyến (mặc định, không cần API key)

| Bước | Công cụ | Ghi chú |
|---|---|---|
| Phụ đề | Phụ đề nhúng → Vosk | Vosk tải mô hình nhỏ (~33–82 MB) lần đầu; cần mạng cho lần tải đầu |
| Dịch | ML Kit Translate | Tải mô hình dịch lần đầu; sau đó dịch ngoại tuyến |
| Giọng đọc | Android TTS `vi-VN` | Cần giọng tiếng Việt trên thiết bị (Google Speech Services) |
| Xuất video | FFmpegKit | Hoàn toàn trên thiết bị |

> **Lưu ý ngôn ngữ nguồn**: với nhận dạng ngoại tuyến Vosk, chế độ **Tự động** dùng mô hình tiếng Anh. Nếu video không phải tiếng Anh và không có phụ đề, hãy chọn đúng ngôn ngữ nguồn trong **Cài đặt → Ngôn ngữ nguồn**.

### Chế độ AI trực tuyến (tùy chọn)

Vào **Cài đặt → AI trực tuyến**, nhập:

- **Base URL**: địa chỉ API tương thích OpenAI, ví dụ `https://api.openai.com/v1`, `https://api.groq.com/openai/v1`, `https://openrouter.ai/api/v1`…
- **API key**: được mã hóa bằng Android Keystore; có thể xóa bất cứ lúc nào.
- **Mô hình**: mặc định `gpt-4o-mini` (dịch), `whisper-1` (nhận dạng), `gpt-4o-mini-tts` + giọng `nova` (giọng đọc). Có thể đổi trong **Tùy chọn nâng cao**.
- Bật từng công cụ AI mong muốn: **Dịch bằng AI**, **Nhận dạng giọng nói → AI**, **Giọng đọc → Giọng AI**.

Các endpoint được gọi:

- `POST {baseUrl}/chat/completions` — dịch phụ đề theo lô, yêu cầu trả về JSON.
- `POST {baseUrl}/audio/transcriptions` — Whisper `verbose_json`, tự fallback nếu nhà cung cấp không hỗ trợ timestamp.
- `POST {baseUrl}/audio/speech` — tạo WAV (tự fallback MP3 rồi chuyển đổi bằng FFmpeg).

> API key không bao giờ được ghi log hoặc gửi đi đâu ngoài endpoint bạn cấu hình. Ứng dụng chỉ cho phép HTTP với `localhost`, `127.0.0.1`, `10.0.2.2`; mọi endpoint khác phải dùng HTTPS.

## Kiểm thử & xác minh

Đã thực hiện trong môi trường phát triển:

- **47 unit test JVM** (`./gradlew :app:testDebugUnitTest`) — bao phủ:
  - Parse SRT/VTT/ASS, làm sạch thẻ, ghi SRT, wrap dòng.
  - Chuẩn hóa cue: cắt overlap, gộp cue ngắn, tách cue dài theo ký tự/thời lượng, giữ toàn bộ văn bản khi cue quá ngắn.
  - Parse kết quả Vosk, phân đoạn từ thành câu; parse Whisper verbose/fallback.
  - Parse JSON dịch của AI (object, mảng có/không có fence, mảng một phần tử, fallback theo dòng).
  - Lập kế hoạch tốc độ đọc TTS; ánh xạ mã/tên ngôn ngữ; kiểm tra cấu hình AI.
  - Sinh lệnh FFmpeg cho mix/replace, burn-in/soft/both/none, copy/transcode, audio gốc không có.
  - Parse WAV 8/16/24/32-bit PCM & float, resample; trộn clip theo timeline, cắt theo slot, chèn silence.
  - Hủy yêu cầu HTTP đang chờ của AI sẽ hủy luôn OkHttp call bên dưới.
- **Android Lint** (`./gradlew :app:lintDebug`): không còn lỗi.
- **Build APK debug** thành công (`app/build/outputs/apk/debug/app-debug.apk`, ~88 MB, `arm64-v8a` + `x86_64`, zipalign 16 KB đạt).
- **Kiểm chứng FFmpeg trên host**: chạy lệnh tương đương với `FfmpegCommandBuilder` (thay `libopenh264` bằng `libx264` của FFmpeg host) trên video mẫu có phụ đề nhúng; xác nhận:
  - Video MP4 đầu ra có H.264 + AAC stereo + `mov_text` tiếng Việt, thời lượng đúng.
  - Phụ đề tiếng Việt ghi cứng hiển thị đúng dấu với font Be Vietnam Pro.
  - Chế độ phụ đề mềm và không phụ đề cũng xuất thành công.
- **Kiểm chứng Vosk trên host**: dùng Vosk desktop + model tiếng Anh nhỏ, chuyển giọng nói tạo bởi FFmpeg `flite` thành JSON từ có timestamp — đúng định dạng PCM 16 kHz mono mà `VoskSpeechRecognizer` sử dụng.

### Chưa kiểm chứng trên thiết bị/emulator

Môi trường build không có KVM nên không thể chạy emulator Android. Các phần cần thiết bị thật để xác minh trực tiếp:

- Luồng UI Compose end-to-end (chọn video, tiến độ, phát video, chia sẻ).
- FFmpegKit native trên Android (đã kiểm chứng lệnh tương đương trên host).
- Android TTS tiếng Việt của nhà sản xuất thiết bị.
- Tải mô hình Vosk/ML Kit và quyền MediaStore trên thiết bị thật.

## Giới hạn đã biết

- **Vosk tự động = tiếng Anh**: Vosk cần mô hình theo ngôn ngữ; chế độ Tự động ngoại tuyến dùng tiếng Anh. Chọn ngôn ngữ nguồn thủ công hoặc dùng Whisper AI để tự động nhận dạng chính xác hơn.
- **Chất lượng Vosk small**: mô hình nhỏ chạy nhanh nhưng có thể sai từ; AI Whisper cho kết quả tốt hơn nếu có API key.
- **Ghi cứng phụ đề** phải mã hóa lại video bằng `libopenh264`, lâu hơn và có thể giảm chất lượng so với bản gốc; chọn **Track phụ đề mềm** để xuất nhanh và giữ nguyên video.
- **Giọng đọc Android** phụ thuộc vào TTS engine trên thiết bị. Nếu thiết bị không có giọng `vi-VN`, hãy cài Google Speech Services hoặc dùng giọng AI.
- **Nhà cung cấp AI** có thể khác nhau về tên mô hình, định dạng phản hồi hoặc hỗ trợ `response_format`; ứng dụng đã có fallback cơ bản nhưng không thể bảo đảm mọi endpoint tương thích OpenAI đều hoạt động giống hệt.
- **Video quá dài**: xử lý trên thiết bị có thể mất nhiều thời gian; foreground service giữ tiến trình chạy nền nhưng nên giữ màn hình/pin khi video dài.

## Giấy phép & thành phần bên thứ ba

- Mã nguồn ứng dụng: dùng cho mục đích phát triển/demo.
- **FFmpegKit maintained** (`dev.ffmpegkit-maintained:ffmpeg-kit-full`): LGPLv3 — bản maintained của FFmpegKit đã ngừng phát triển; xem giấy phép đi kèm trong AAR.
- **Vosk**: Apache License 2.0.
- **ML Kit Translate / Language ID**: điều khoản của Google ML Kit.
- **AndroidX / Media3 / OkHttp / Gson**: giấy phép tương ứng của từng dự án.
- **Be Vietnam Pro**: SIL Open Font License 1.1 — giấy phép nằm tại `app/src/main/assets/licenses/BeVietnamPro-OFL.txt`.
