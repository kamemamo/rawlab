import CoreImage
import Foundation

// 自前デコーダー(Mac 版)の結果を、そのままの float で書き出す。Android 版と比べるための道具。
// 並び: 幅 Int32, 高さ Int32, そのあと R, G, B の Float32(向きを直したあと、左上から)
let args = CommandLine.arguments
var options = DecodeOptions(halfSize: args[3] == "half")
options.vignetteCorrection = true  // iPhone 版と同じ
do {
    let image = try NativeDecoder().decode(URL(fileURLWithPath: args[1]), options: options).image
    let w = Int(image.extent.width), h = Int(image.extent.height)
    var rgba = [Float](repeating: 0, count: w * h * 4)
    let linear = CGColorSpace(name: CGColorSpace.extendedLinearSRGB)!
    let context = CIContext(options: [.workingColorSpace: linear, .workingFormat: CIFormat.RGBAf.rawValue])
    context.render(image, toBitmap: &rgba, rowBytes: w * 16, bounds: image.extent, format: .RGBAf, colorSpace: linear)
    var out = [Float](repeating: 0, count: w * h * 3)
    out.withUnsafeMutableBufferPointer { dst in
        for i in 0..<(w * h) { for c in 0..<3 { dst[i * 3 + c] = rgba[i * 4 + c] } }
    }
    var data = Data()
    for v in [Int32(w), Int32(h)] { withUnsafeBytes(of: v) { data.append(contentsOf: $0) } }
    out.withUnsafeBytes { data.append(contentsOf: $0) }
    try data.write(to: URL(fileURLWithPath: args[2]))
} catch {
    print("Mac: \(error.localizedDescription)")
    exit(1)
}
