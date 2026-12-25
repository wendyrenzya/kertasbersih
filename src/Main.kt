import kertasbersih.Filter
import kertasbersih.KertasBersih
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess

/** Contoh pemakaian di komputer: java -jar kertasbersih.jar foto.jpg hasil.png [FILTER] */
fun main(args: Array<String>) {
    if (args.size < 2) {
        println("Pakai: <masuk> <keluar.png> [${Filter.entries.joinToString("|")}]")
        exitProcess(1)
    }
    val image = ImageIO.read(File(args[0])) ?: error("Bukan gambar: ${args[0]}")
    val w = image.width
    val h = image.height
    val pixels = image.getRGB(0, 0, w, h, null, 0, w)
    KertasBersih.apply(pixels, w, h, Filter.valueOf(args.getOrElse(2) { "CERAH" }))
    val result = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    result.setRGB(0, 0, w, h, pixels, 0, w)
    ImageIO.write(result, "png", File(args[1]))
}
