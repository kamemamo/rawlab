package io.github.kamemamo.rawlab.decoder

import kotlin.math.pow

/** 画面に出す撮影情報 */
data class RawMetadata(
    val make: String,
    val model: String,
    val lens: String,
    val iso: Double,
    /** 秒 */
    val shutter: Double,
    val aperture: Double,
    val focalLength: Double,
    /** EXIF のままの形(yyyy:MM:dd HH:mm:ss) */
    val dateTime: String?,
    /** 向きを直したあとの大きさ */
    val width: Int,
    val height: Int,
)

/**
 * RawLab の自前のデコーダー。Native/NativeDecoder.swift を Kotlin に移植したもので、Android の機能には頼らない。
 * 開けるのは DNG(ベイヤー配列と、デモザイク済みの RGB)だけ。色の値がファイルの中にあるので、機種を問わない。
 * NEF や ORF は機種ごとの色の値が要るので、スマートフォン版では扱わない
 */
class NativeDecoder private constructor(private val file: DngFile) {
    companion object {
        /**
         * ファイルの中身を解析する(展開はまだしない)。形式は拡張子ではなく中身で見分ける
         * (Android の「ファイル」から渡されるものは、名前が分からないことがあるため)
         */
        fun open(data: ByteArray): NativeDecoder = guarded {
            val tiff = TiffReader.open(data)
            val ifd0 = attempt { tiff.ifd(tiff.firstIfdOffset) } ?: throw RawException("IFD が読めません")
            // DNGVersion が必ずある
            if (ifd0[50706] == null) throw RawException("開けるのは DNG だけです。NEF などは、DNG に変換すると開けます")
            NativeDecoder(DngFile(data))
        }

        /** 壊れたファイルで範囲の外を読もうとしたときも、アプリを落とさず理由として返す */
        private inline fun <T> guarded(body: () -> T): T = try {
            body()
        } catch (e: IndexOutOfBoundsException) {
            throw RawException("ファイルが壊れていて読めません")
        } catch (e: ArithmeticException) {
            throw RawException("ファイルが壊れていて読めません")
        } catch (e: NegativeArraySizeException) {
            throw RawException("ファイルが壊れていて読めません")
        }
    }

    /** 開けない理由(開けるなら null) */
    val unsupportedReason: String? get() = file.unsupportedReason

    /** 圧縮を解いて、現像できる形にする */
    fun decode(): SensorImage = guarded {
        unsupportedReason?.let { throw RawException(it) }
        val color = file.colorMatrix?.let(CameraColor::conversion) ?: throw RawException("色の行列を計算できません")
        // 撮影時の WB: AsShotNeutral(カメラの RGB での白)の逆数を、緑 = 1 にそろえる
        val wb = file.asShotNeutral?.let { n -> FloatArray(3) { (n[1] / n[it]).toFloat() } } ?: color.daylight
        // 使う範囲(ActiveArea)だけを見る。CFA と黒レベルの模様はこの左上が基準
        val a = file.activeArea
        val width = a.right - a.left
        val height = a.bottom - a.top
        val origin = a.top * file.rawWidth + a.left
        val black = FloatArray(file.black.values.size) { file.black.values[it].toFloat() }
        if (file.isLinearRaw) {
            // 黒レベルは色ごと(3 個)か、全部同じ(1 個)
            val perColor = FloatArray(3) { if (black.size >= 3) black[it] else black.firstOrNull() ?: 0f }
            val gain = 2.0.pow(file.baselineExposure).toFloat()
            return RgbImage(
                width, height, file.orientation, FloatArray(9) { color.matrix[it] * gain }, file.vignette,
                file.decode(), origin, file.rawWidth, perColor, file.whiteLevel.toFloat(), wb,
            )
        }
        return BayerImage(
            width, height, file.orientation, color.matrix, file.vignette, file.cfa!!, file.decode(), origin, file.rawWidth,
            file.black.rows, file.black.cols, black, file.whiteLevel.toFloat(), wb,
        )
    }

    val metadata: RawMetadata by lazy {
        val e = file.exif
        val a = file.activeArea
        val w = a.right - a.left
        val h = a.bottom - a.top
        val rotated = file.orientation in 5..8
        RawMetadata(
            file.make, file.model, e.lensModel.orEmpty(), e.iso, e.exposureTime, e.fNumber, e.focalLength, e.dateTimeOriginal,
            if (rotated) h else w, if (rotated) w else h,
        )
    }
}
