package io.github.kamemamo.rawlab.develop

/** 調整の値。意味と範囲は iPhone 版(DevelopSettings と Param)と同じ */
data class Adjustments(
    /** EV、-2.5〜2.5 */
    val exposure: Double = 0.0,
    /** -1〜1 */
    val contrast: Double = 0.0,
    /** 色温度の補正(K)、-5000〜5000。+ で暖かく */
    val temperature: Double = 0.0,
    /** 色かぶり、-60〜60。+ でマゼンタ寄り */
    val tint: Double = 0.0,
    /** 0〜1 */
    val highlights: Double = 0.0,
    /** -1〜1 */
    val shadows: Double = 0.0,
    /** -1〜1 */
    val saturation: Double = 0.0,
    /** 自然な彩度、-1〜1 */
    val vibrance: Double = 0.0,
    /** トーンカーブの点。空なら直線 */
    val curve: List<CurvePoint> = emptyList(),
)
