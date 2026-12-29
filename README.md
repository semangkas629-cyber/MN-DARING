# MN FITUR 2 — Versi Baru

Ini adalah salinan proyek Android lengkap untuk aplikasi kedua. ID aplikasi diatur menjadi `com.mnfitur.app.v2` agar dapat dipasang berdampingan dengan MN FITUR lama. Nama tampilan aplikasi: **MN FITUR 2**.

## Isi proyek
- `app/` — source Android Kotlin + Jetpack Compose dan ikon launcher.
- `backend/` — source backend Node.js yang ada di proyek asal.
- `.github/workflows/build-debug-apk.yml` — workflow GitHub Actions untuk membangun APK debug.
- File Gradle dan dokumentasi build.

## Cara memasukkan ke repository GitHub baru
1. Ekstrak ZIP ini di HP/komputer.
2. Buka folder hasil ekstrak `MN-FITUR-main`.
3. Di repository GitHub BARU yang kosong, pilih **Add file → Upload files**.
4. Upload seluruh ISI folder `MN-FITUR-main` (folder `.github` juga harus ikut), bukan file ZIP-nya.
5. Commit perubahan.
6. Buka tab **Actions**, pilih **Build MN FITUR debug APK**, lalu **Run workflow**.
7. Setelah selesai, buka hasil run dan unduh artifact `MN-FITUR-debug-apk`. Di dalamnya ada `app-debug.apk`.

## Catatan penting
- ZIP ini adalah source project, bukan APK siap pasang. APK dibuat oleh GitHub Actions.
- Build belum dijalankan/diuji di lingkungan Android pada saat paket ini dibuat. Pastikan workflow selesai hijau sebelum memasang APK.
- Backend tetap memakai konfigurasi proyek asal; jangan menganggap backend sudah dideploy atau pairing sudah teruji.
- Fitur yang melibatkan lokasi, kamera, layar, atau laporan penggunaan harus digunakan dengan izin Android dan persetujuan jelas dari pemilik perangkat.
