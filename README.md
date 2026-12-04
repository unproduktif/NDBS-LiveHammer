# NDBS LiveHammer

Aplikasi lelang desktop Java Swing. Jalankan **satu server**, satu jendela pelelang, dan satu atau lebih jendela penawar. Database hanya berada di server. Setiap barang mempunyai harga, pemimpin, riwayat, dan batas waktu sendiri.

## Menjalankan di VS Code (Windows)

1. Pasang **JDK 17 atau lebih baru** dan ekstensi **Extension Pack for Java**. Di VS Code pilih **File → Open Folder** dan buka folder proyek yang memuat `src`, `lib`, dan `README.md` ini.
2. Buka **Run and Debug** (`Ctrl+Shift+D`). Pilih **LiveHammer: Server**, lalu klik ▶. Pada **Terminal**, ketik password admin untuk sesi server itu, lalu tekan Enter. Karakter password tidak ditampilkan. Tunggu tulisan `LiveHammer | TCP 7777 ... | UDP 9999 ...`. Biarkan server berjalan.
3. Pada daftar yang sama pilih **LiveHammer: Admin**, klik ▶. Biarkan alamat `127.0.0.1` untuk satu laptop. Masukkan password dari langkah 2. Katalog baru masih kosong. Buka tab **+ Tambah barang**, isi formulir, lalu klik **Tambah ke katalog**. Pilih barang berstatus **Belum dibuka** dan klik **Buka lelang**.
4. Pilih **LiveHammer: Bidder**, klik ▶. Peserta baru memilih **Daftar peserta**, mengisi nama akun unik, nama tampilan, dan password. Setelah berhasil, masuk dengan akun tersebut. **Akun dari versi sebelumnya langsung memilih Masuk.**
5. Pilih barang berstatus **Berlangsung** dan klik nominal atau isi nominal sendiri. Untuk demo multi-barang, buka dua barang dari admin dan tawar pada keduanya. Untuk peserta tambahan, jalankan `BidderAuctionGUI` di terminal atau laptop lain.

Tidak memerlukan `.ps1`, Maven, atau instalasi SQLite terpisah. Driver JDBC sudah tersedia di `lib/`.

### Alternatif: Command Prompt

Buka **Command Prompt (`cmd`)** di folder proyek. Kompilasi satu kali dan ulangi jika source berubah:

```bat
javac --release 17 -encoding UTF-8 -d build src\*.java
```

Di tiga terminal terpisah, selalu mulai dari folder proyek:

| Terminal | Perintah |
|---|---|
| 1 — server | `java --enable-native-access=ALL-UNNAMED -cp "build;lib/*" LiveHammerServer` |
| 2 — admin | `java -cp build AdminAuctionGUI` |
| 3 — bidder | `java -cp build BidderAuctionGUI` |

Jika server berjalan tanpa terminal interaktif, sediakan variabel lingkungan `LIVEHAMMER_ADMIN_PASSWORD` sebelum menjalankan Java. Untuk mengakhiri server di terminal, tekan `Ctrl+C`.

### Berbeda perangkat

Sambungkan laptop ke jaringan yang sama. Gunakan **IPv4 laptop server** dari `ipconfig` di form klien, bukan `127.0.0.1`. Gunakan versi program yang sama. Izinkan Java pada jaringan privat: **TCP 7777** masuk ke server, dan **UDP dari port server 9999** menuju port dinamis klien. Jika UDP tidak sampai, klien memperkirakan hitung mundur dari informasi TCP terakhir; hanya server yang berhak menetapkan hasil.

### TLS untuk jaringan tidak tepercaya

Mode biasa menggunakan TCP tanpa enkripsi untuk demo LAN. Untuk TLS, gunakan sertifikat yang dipercaya klien dan memuat IP/hostname server pada Subject Alternative Name. Contoh pembuatan sertifikat demo untuk IP `192.168.1.10` (sesuaikan terlebih dahulu):

```bat
keytool -genkeypair -alias livehammer -keyalg RSA -keysize 3072 -validity 365 -storetype PKCS12 -keystore server.p12 -dname "CN=LiveHammer" -ext "SAN=ip:192.168.1.10"
keytool -exportcert -rfc -alias livehammer -keystore server.p12 -file livehammer.crt
```

Salin hanya sertifikat publik `livehammer.crt` melalui jalur yang dikenal, lalu pada klien:

```bat
keytool -importcert -alias livehammer -file livehammer.crt -keystore client-trust.p12 -storetype PKCS12
```

Tambahkan opsi berikut **sebelum `-cp`** pada perintah Java. Ganti `PASSWORD_STORE` dengan password keystore/truststore (bukan password akun lelang):

- **Server:** `-Dhammer.tls=true -Djavax.net.ssl.keyStore=server.p12 -Djavax.net.ssl.keyStorePassword=PASSWORD_STORE`
- **Setiap klien:** `-Dhammer.tls=true -Djavax.net.ssl.trustStore=client-trust.p12 -Djavax.net.ssl.trustStorePassword=PASSWORD_STORE`

TLS melindungi TCP; datagram timer tetap hanya berisi ID barang, sisa detik dan versi. Jangan bagikan keystore privat server atau database bersama aplikasi klien.

## Penyimpanan dan identitas

| Lokasi | Isi |
|---|---|
| `src/` | Program server, database, jaringan, dan GUI. Tiga kelas utama bernama sama dengan konfigurasi Run di atas. |
| `assets/icons/`, `assets/images/` | Ikon LiveHammer dan ilustrasi papan lelang untuk login. |
| `lib/` | Driver `sqlite-jdbc-3.50.3.0.jar`. |
| `data/livehammer.db` | Database lokal server untuk akun, barang, foto, bid, dan hasil. Database baru dibuat kosong, tanpa barang contoh. Data yang tersimpan dipakai kembali setelah restart. |
| `exports/` | Lokasi awal **Ekspor CSV** di laptop admin. Lokasi lain bisa dipilih. |
| `build/` | Hasil kompilasi lokal. |

Untuk memakai database demo terpisah, tambahkan `-Dhammer.db=data/demo.db` sebelum `-cp` pada server. Buka program **dari root proyek** agar aset dan data ditemukan dengan benar. Pada SQLite mode WAL, jangan pindahkan hanya `.db` ketika `-wal` masih berisi transaksi. Gunakan SQLite Backup API untuk salinan konsisten.

- Nama akun baru: 3–32 karakter ASCII (huruf/angka, lalu boleh titik, `_`, `-`). Awalan `admin` dicadangkan. `budi.047` dan `BUDI.047` merupakan akun yang sama. Untuk akun lama, nama akun dan password tetap berlaku; ID lama dan relasi riwayat dipertahankan.
- Nama tampilan boleh sama. `Budi (budi.047)` dan `Budi (budi.052)` berbeda pada riwayat dan hasil lelang. Akun aktif tidak bisa digunakan sekaligus di dua perangkat. Setelah menutup sesi lama, gunakan **Coba lagi**; jika koneksi lama putus mendadak, tunggu deteksi timeout.
- Login salah tidak membuat akun baru. Password peserta disimpan sebagai hash bersalt. Penghitungan hash dilakukan di luar bagian yang mengunci transaksi bid.
- Riwayat dibuka mulai dari **50 bid terbaru**. Pilih **Muat sebelumnya** untuk data yang lebih lama. Bid baru tetap masuk saat riwayat sedang dilihat.

## Kesesuaian dengan [modul praktikum Pemrograman Internet](https://ramads.github.io/mk/prognet/)

| Modul | Implementasi dan cara menunjukkannya |
|---|---|
| 1. Stream I/O | `AuctionConnection`, `LiveHammerServer`, `ImageUtil`: pesan karakter UTF-8 di-buffer; file/foto dibaca sebagai byte. Coba foto lokal dan ekspor CSV. |
| 2. URL & URLConnection | `ImageUtil.urlToBase64`: tab admin **Tambah barang → URL** membaca respons HTTP(S) lewat `HttpURLConnection`, dengan timeout dan batas ukuran. |
| 3. Thread & Multithreading | `LiveHammerServer` memakai thread pool dan penjadwal; `AuctionConnection` memiliki listener TCP/UDP dan penulis TCP. `SwingWorker` menangani pemuatan gambar/ekspor di luar thread GUI. |
| 4. Sinkronisasi Thread | Di `LiveHammerServer`, validasi bid, transaksi SQLite dan pengantrean pengumuman dijalankan berurutan di bawah monitor server. Dua peserta yang menawar harga minimum sama hanya menghasilkan satu bid sah pada harga itu. |
| 5. Socket TCP/IP | `ServerSocket`/`Socket` untuk daftar, masuk, penawaran, katalog, riwayat dan pengumuman pemenang. |
| 6. Socket UDP | `DatagramSocket`/`DatagramPacket` mengirim hitung mundur per barang. Paket terlambat dari versi lama tidak boleh mengubah hasil TCP. |

**Perbedaan dengan contoh praktikum:** Modul 2 juga mencontohkan membaca halaman web dan `DataInputStream`/`DataOutputStream`. Di sini resource adalah foto; aplikasi membutuhkan byte gambar dan protokol pesan teks, bukan parsing HTML atau stream angka biner. Modul 3 menggunakan pekerjaan lelang, bukan perhitungan sinus/cosinus. Modul 4 mencegah konflik transaksi, bukan sengaja membuat deadlock. Modul 5–6 memberi contoh echo: di sini server **memvalidasi dan mengumumkan** bid melalui TCP serta **mengirim detak satu arah** melalui UDP. Mengirim hasil pemenang hanya lewat UDP berisiko hilang atau tiba tidak berurutan. SQLite/JDBC, autentikasi, TLS, dan Swing adalah lapisan tambahan; keenam konsep jaringan tetap dipakai.
