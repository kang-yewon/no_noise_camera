# no_noise_camera

셔터음 없이 촬영하는 Android 무음 카메라 앱 (Kotlin + Jetpack Compose + CameraX).

## 특징
- **완전 무음 촬영**: `ImageCapture` 대신 `CameraX ImageAnalysis` 고해상도 프레임 캡처 방식을 사용하여 국내/일본 기기에서도 하드웨어 셔터음이 발생하지 않음
- **자동 갤러리 저장**: `Pictures/NoNoiseCamera` 폴더에 JPEG(95%) 저장 및 전면 카메라 좌우 반전/회전 보정
- **편의 기능**: 탭 초점, 핀치 줌 & 배율 버튼, 후면 조명(토치), 타이머(3/5/10초), 3x3 격자, 전/후면 전환, 최근 사진 바로가기

## 빌드
```bash
./gradlew assembleDebug
```
APK 경로: `app/build/outputs/apk/debug/app-debug.apk`
