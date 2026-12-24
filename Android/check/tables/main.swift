import CoreImage
import Foundation

// iPhone 版の調整のうち、式が公開されていない Core Image のフィルターの入出力を測って、
// Android 版が補間に使う表(adjust.bin)にする。使い方: check/make-tables.sh
let linear = CGColorSpace(name: CGColorSpace.extendedLinearSRGB)!
let context = CIContext(options: [.workingColorSpace: linear, .workingFormat: CIFormat.RGBAf.rawValue])

/// R, G, B の並びにフィルターをかけた結果
func run(_ rgb: [Float], _ name: String, _ parameters: [String: Any]) -> [Float] {
    let count = rgb.count / 3, w = min(count, 1024), h = (count + w - 1) / w
    var rgba = [Float](repeating: 1, count: w * h * 4)
    for i in 0..<count { for c in 0..<3 { rgba[i * 4 + c] = rgb[i * 3 + c] } }
    let image = CIImage(bitmapData: rgba.withUnsafeBufferPointer { Data(buffer: $0) }, bytesPerRow: w * 16,
                        size: CGSize(width: w, height: h), format: .RGBAf, colorSpace: linear)
    context.render(image.applyingFilter(name, parameters: parameters), toBitmap: &rgba, rowBytes: w * 16,
                   bounds: image.extent, format: .RGBAf, colorSpace: linear)
    var out = [Float](repeating: 0, count: count * 3)
    for i in 0..<count { for c in 0..<3 { out[i * 3 + c] = rgba[i * 4 + c] } }
    return out
}

func decode(_ v: Float) -> Float { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }

var file = Data()
func put(_ v: [Float]) { v.withUnsafeBufferPointer { file.append(Data(buffer: $0)) } }

// 1. ホワイトバランス: 色温度 -5000...4500(100 刻み)× 色かぶり -60...60(5 刻み)ごとの 3×3 行列。
//    4500 を超えると Core Image は何もしなくなるので、表は 4500 まで
for t in stride(from: -5000, through: 4500, by: 100) {
    for tint in stride(from: -60, through: 60, by: 5) {
        put(run([1, 0, 0, 0, 1, 0, 0, 0, 1], "CITemperatureAndTint", [
            "inputNeutral": CIVector(x: 6500, y: 0),
            "inputTargetNeutral": CIVector(x: CGFloat(6500 - t), y: CGFloat(-tint)),
        ]))
    }
}

// 2. ハイライト: 強さ 0...1(0.05 刻み)× 画素の最大値 m × その色の値(m に対する割合)→ 出力。
//    m = (i / 32)²(0...16)、割合 = (j / 64)²。出力は平方根にして 0...1.5 を 16bit で持つ
for a in 0...20 {
    var rgb = [Float]()
    for i in 0...128 {
        for j in 0...64 {
            let m = pow(Float(i) / 32, 2)
            rgb += [m, m * pow(Float(j) / 64, 2), 0]
        }
    }
    let out = run(rgb, "CIHighlightShadowAdjust", [
        "inputHighlightAmount": 1 - Double(a) / 20, "inputShadowAmount": 0.0,
    ])
    let table = stride(from: 1, to: out.count, by: 3).map { UInt16(min(max(out[$0], 0).squareRoot() / 1.5, 1) * 65535) }
    table.withUnsafeBufferPointer { file.append(Data(buffer: $0)) }
}

// 3. 自然な彩度: 出力 = 平均 + s ×(入力 - 平均)の s を、sRGB ガンマの 33³ の格子で(4096 で 1)。
//    下げる側は強さに比例するので -1 だけ、上げる側は 5 段階
let n = 33
var grid = [Float]()
for b in 0..<n { for g in 0..<n { for r in 0..<n {
    // 色が 0 や 1 に張り付いた所では上げる余地がなくて測れないので、わずかに内側で測る
    grid += [r, g, b].map { min(max(decode(Float($0) / Float(n - 1)), 0.0005), 0.998) }
} } }
// 灰色では色の偏りがなくて s が決まらないので、ごくわずかに色を付けて測る
for i in 0..<n {
    let k = (i * n * n + i * n + i) * 3
    grid[k + 1] *= 0.995
}
for amount in [-1, 0.1, 0.25, 0.5, 0.75, 1] {
    let out = run(grid, "CIVibrance", ["inputAmount": amount])
    let table: [UInt16] = (0..<(n * n * n)).map { i in
        let p = Array(grid[(i * 3)..<(i * 3 + 3)]), q = Array(out[(i * 3)..<(i * 3 + 3)])
        let mp = (p[0] + p[1] + p[2]) / 3, mq = (q[0] + q[1] + q[2]) / 3
        var dot: Float = 0, square: Float = 0
        for c in 0..<3 { dot += (p[c] - mp) * (q[c] - mq); square += (p[c] - mp) * (p[c] - mp) }
        return UInt16(min(max(square > 0 ? dot / square : 1, 0), 15.9) * 4096)
    }
    table.withUnsafeBufferPointer { file.append(Data(buffer: $0)) }
}
try file.write(to: URL(fileURLWithPath: CommandLine.arguments[1]))
