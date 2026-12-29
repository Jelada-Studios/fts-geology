# Deney sürümü (Aralık 2026)

Bu dal, risk skorunun sınandığı 21-22 Aralık 2026 deneylerinde kullanılan sürümün kaynak kodudur. Oyuncular için hazırlanmış
bir yayın değildir; amacı deneyin başkalarınca da tekrarlanabilmesidir. Lisansı GPL-3.0'dır.

## Kurulum

1. Minecraft Java Edition 1.20.1 ve Forge 47 (ya da 1.20.1 için daha yenisi) kurulur.
2. `fts-geology-edu403b.jar` dosyası `mods` klasörüne konur. Aynı klasörde modun başka bir sürümü bulunmamalıdır.
3. Hileler açık, yeni bir dünya oluşturulur. Dünya türü: **FT's Geology (Relief)**, oyun kipi: yaratıcı.

## Risk skoruna bakmak

- **F7**: bulunulan yerin risk skorunu ve depremin anlık değerlerini gösteren paneli açar.
- `/geology risk`: bulunulan yerin risk skorunu, bileşenlerini ve neyin iyileştirilebileceğini yazar.

## Deneyi tekrarlamak

`/geology experiment auto` komutu uygun yeri arar, evleri kurar, depremi oluşturur, hasarı sayar, araziyi eski hâline getirir ve
bunu beş kez tekrarlar. `/geology experiment auto stop` durdurur. Kullanılan plan oyun
klasöründe `config/fts_geology/experiments/plans/` altındadır.

Sonuçlar oyun klasöründe `config/fts_geology/experiments/runs/` altına CSV olarak kaydedilir: her satır bir evdir; konumu,
malzemesi, temeli, zemini, kırılma hattına ve levha sınırına uzaklığı, risk skoru, blok sayısı ve yıkılan blok sayısı yazılıdır.

Hasar olasılıkla hesaplandığı için sonuçlar her tekrarda biraz değişir.

## Derleme

`gradlew build` (Java 17). Çıkan dosya: `build/libs/`.
