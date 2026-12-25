# kertasbersih

Filter foto dokumen dalam Kotlin murni: menghilangkan bayangan, mencerahkan kertas, menjaga warna stempel.

![Foto asli, filter CERAH, filter FOTOKOPI](docs/contoh.jpg)

Kiri foto asli, tengah `CERAH`, kanan `FOTOKOPI`. Contoh memakai foto nota buatan.

Filter: CERAH, STEMPEL, PUDAR, KARTU, KREM, HITAM, TAJAM, PAPAN, RATA, ALAMI, FOTOKOPI, ASLI.

## Coba dari terminal

```sh
kotlinc src/*.kt -include-runtime -d kertasbersih.jar
java -jar kertasbersih.jar foto.jpg hasil.png CERAH
```

Di aplikasi, panggil `KertasBersih.apply(pixels, lebar, tinggi, filter)` dengan piksel ARGB.

Lisensi: MIT
