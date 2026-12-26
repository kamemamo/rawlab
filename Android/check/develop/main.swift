import CoreImage
import Foundation

// iPhone 版の現像(DevelopPipeline)で、cases.txt の調整をかけた結果を Display P3 の 8bit で書き出す。
// 引数: 入力(幅・高さ Int32 + RGB Float32)cases.txt 出力(調整の順に RGBA を並べたもの)
let args = CommandLine.arguments
let input = try Data(contentsOf: URL(fileURLWithPath: args[1]))
let (w, h) = input.withUnsafeBytes { (Int($0.loadUnaligned(as: Int32.self)), Int($0.loadUnaligned(fromByteOffset: 4, as: Int32.self))) }
var rgba = [Float](repeating: 1, count: w * h * 4)
input.withUnsafeBytes { p in
    let v = UnsafeRawBufferPointer(rebasing: p[8...]).bindMemory(to: Float.self)
    for i in 0..<(w * h) { for c in 0..<3 { rgba[i * 4 + c] = v[i * 3 + c] } }
}
let image = CIImage(bitmapData: rgba.withUnsafeBufferPointer { Data(buffer: $0) }, bytesPerRow: w * 16,
                    size: CGSize(width: w, height: h), format: .RGBAf, colorSpace: CGColorSpace(name: CGColorSpace.linearSRGB))
var output = Data()
for line in try String(contentsOfFile: args[2], encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
    let fields = line.split(separator: " ")
    let v = fields.prefix(8).map { Double($0)! }
    var s = DevelopSettings()
    (s.exposure, s.contrast, s.temperature, s.tint) = (v[0], v[1], v[2], v[3])
    (s.highlights, s.shadows, s.saturation, s.vibrance) = (v[4], v[5], v[6], v[7])
    s.curve = fields.dropFirst(8).map { p in
        let xy = p.split(separator: ",").map { Double($0)! }
        return CurvePoint(x: xy[0], y: xy[1])
    }
    var out = [UInt8](repeating: 0, count: w * h * 4)
    DevelopPipeline.context.render(DevelopPipeline.apply(s, to: image), toBitmap: &out, rowBytes: w * 4, bounds: image.extent,
                                   format: .RGBA8, colorSpace: CGColorSpace(name: CGColorSpace.displayP3))
    output.append(contentsOf: out)
}
try output.write(to: URL(fileURLWithPath: args[3]))
