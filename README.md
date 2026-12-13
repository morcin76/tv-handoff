# 📺 TV Handoff (`v1.0.0`)

PC'de Chrome'da izlediğin videoları (YouTube, film/dizi siteleri, HLS `.m3u8`, DASH `.mpd`, `.mp4` ve altyazılar) **ekran yansıtmadan**, kayıpsız **60fps / 4K** kalitede aynı ağdaki Android TV'ye devreder. Video TV'de başladığı an **PC'yi kapatabilirsin**, yayın TV'de kesintisiz devam eder.

## Kurulum

### 1. Android TV Uygulamasını Kurma
1. `TV-Handoff-v1.0.0.apk` dosyasını Android TV'ye atın (USB bellek, "Send Files to TV" uygulaması veya ADB: `adb install -r TV-Handoff-v1.0.0.apk`).
2. Android TV'de **TV Handoff** uygulamasını açın.
3. Ekranda görünen yerel adresi not alın (ör. `192.168.1.45:8765`).

*(APK'yı kendiniz yeniden derlemek isterseniz `android-tv-app\build-apk.ps1` dosyasını PowerShell'de çalıştırabilirsiniz.)*

### 2. Chrome Eklentisini Yükleme
1. Chrome'da `chrome://extensions` adresini açın.
2. Sağ üstten **Geliştirici modu (Developer mode)** anahtarını açın.
3. **Paketlenmemiş öğe yükle (Load unpacked)** butonuna tıklayın ve `chrome-extension` klasörünü seçin.
4. Eklenti ikonunu tarayıcı çubuğuna sabitleyin.

### 3. Kullanım
1. Eklentiyi açıp TV'de yazan IP adresini (`192.168.1.x`) bir kez girin ve **Test Et**'e basın.
2. Herhangi bir sitede videoyu 1–2 saniye oynatın (eklenti ikonunda yakalanan akış sayısı veya `YT` görünür).
3. Eklentiyi açıp **TV'de Aç**'a tıklayın.
4. Video TV'de kaldığın saniyeden donanım hızlandırmalı açılır; istersen PC'yi hemen kapatabilirsin.
