import AppKit

// iPhone 版のアイコンから、Google Play 用のアイコンとフィーチャー グラフィックを作る。
// 使い方: swift Android/store/make-graphics.swift (リポジトリの一番上で実行)
let store = "Android/store/"
let icon = NSImage(contentsOfFile: "iOS/RawLab/Assets.xcassets/AppIcon.appiconset/AppIcon.png")!

func write(_ name: String, _ w: Int, _ h: Int, alpha: Bool, draw: () -> Void) {
    let context = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                            space: CGColorSpace(name: CGColorSpace.sRGB)!,
                            bitmapInfo: (alpha ? CGImageAlphaInfo.premultipliedLast : .noneSkipLast).rawValue)!
    context.interpolationQuality = .high
    NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
    draw()
    let png = NSBitmapImageRep(cgImage: context.makeImage()!).representation(using: .png, properties: [:])!
    try! png.write(to: URL(fileURLWithPath: store + name))
}
func text(_ s: String, _ size: CGFloat, _ weight: NSFont.Weight, _ color: NSColor, x: CGFloat, y: CGFloat) {
    (s as NSString).draw(at: NSPoint(x: x, y: y), withAttributes: [
        .font: NSFont.systemFont(ofSize: size, weight: weight), .foregroundColor: color,
    ])
}

write("icon-512.png", 512, 512, alpha: true) { icon.draw(in: NSRect(x: 0, y: 0, width: 512, height: 512)) }
write("feature-graphic.png", 1024, 500, alpha: false) {
    NSGradient(starting: NSColor(white: 0.17, alpha: 1), ending: NSColor(white: 0.03, alpha: 1))!
        .draw(in: NSRect(x: 0, y: 0, width: 1024, height: 500), angle: -90)
    let box = NSRect(x: 80, y: 90, width: 320, height: 320)
    NSGraphicsContext.saveGraphicsState()
    NSBezierPath(roundedRect: box, xRadius: 72, yRadius: 72).addClip()
    icon.draw(in: box)
    NSGraphicsContext.restoreGraphicsState()
    text("RawLab", 92, .bold, .white, x: 452, y: 248)
    text("DNG（RAW）をスマホで現像", 34, .semibold, NSColor(white: 0.78, alpha: 1), x: 458, y: 190)
    text("円弧のダイヤルで、明るさと色を仕上げる", 25, .semibold, NSColor(red: 1, green: 0.84, blue: 0, alpha: 1), x: 458, y: 136)
}
