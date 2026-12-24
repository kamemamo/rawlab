import Foundation

// MARK: - デモザイク

enum Demosaic {
    /// 周りを 2 画素ずつ鏡写しで広げた面(端の処理をなくして中のループを単純にする)
    private static func padded(_ plane: [Float], _ w: Int, _ h: Int) -> (data: [Float], stride: Int) {
        let pw = w + 4, ph = h + 4
        var out = [Float](repeating: 0, count: pw * ph)
        func mirror(_ v: Int, _ n: Int) -> Int { v < 0 ? -v : (v >= n ? 2 * n - 2 - v : v) }
        for py in 0..<ph {
            let sy = mirror(py - 2, h)
            for px in 0..<pw {
                out[py * pw + px] = plane[sy * w + mirror(px - 2, w)]
            }
        }
        return (out, pw)
    }

    /// 2×2 を 1 画素に(緑は 2 つの平均)。補間しないので速くて正確、サイズは半分
    static func superpixel(_ plane: [Float], _ w: Int, _ h: Int, _ pat: [Int]) -> ([Float], Int, Int) {
        let ow = w / 2, oh = h / 2
        var out = [Float](repeating: 1, count: ow * oh * 4)
        plane.withUnsafeBufferPointer { src in
            out.withUnsafeMutableBufferPointer { dst in
                DispatchQueue.concurrentPerform(iterations: oh) { oy in
                    for ox in 0..<ow {
                        var rgb: (Float, Float, Float) = (0, 0, 0)
                        for k in 0..<4 {
                            let v = src[(oy * 2 + k / 2) * w + ox * 2 + k % 2]
                            switch pat[k] {
                            case 0: rgb.0 = v
                            case 2: rgb.2 = v
                            default: rgb.1 += v * 0.5
                            }
                        }
                        let o = (oy * ow + ox) * 4
                        dst[o] = rgb.0
                        dst[o + 1] = rgb.1
                        dst[o + 2] = rgb.2
                    }
                }
            }
        }
        return (out, ow, oh)
    }

    static func bilinear(_ plane: [Float], _ w: Int, _ h: Int, _ pat: [Int], upper: [Float] = [1, 1, 1],
                         lower: Float = 0) -> [Float] {
        interpolate(plane, w, h, pat, upper, lower) { p, s, color, rowColor in
            // p は中心を指すポインタ。s は 1 行分の幅
            let n = p[-s], so = p[s], we = p[-1], e = p[1]
            if color == 1 {
                let row = (we + e) * 0.5, col = (n + so) * 0.5
                return rowColor == 0 ? (row, p[0], col) : (col, p[0], row)
            }
            let g = (n + so + we + e) * 0.25
            let diag = (p[-s - 1] + p[-s + 1] + p[s - 1] + p[s + 1]) * 0.25
            return color == 0 ? (p[0], g, diag) : (diag, g, p[0])
        }
    }

    /// Malvar-He-Cutler (2004): 5×5 の線形補間に、同じ色の勾配で補正をかける
    static func malvar(_ plane: [Float], _ w: Int, _ h: Int, _ pat: [Int], upper: [Float] = [1, 1, 1],
                       lower: Float = 0) -> [Float] {
        interpolate(plane, w, h, pat, upper, lower) { p, s, color, rowColor in
            let c = p[0]
            let n = p[-s], so = p[s], we = p[-1], e = p[1]
            let nn = p[-2 * s], ss = p[2 * s], ww = p[-2], ee = p[2]
            let diag = p[-s - 1] + p[-s + 1] + p[s - 1] + p[s + 1]
            if color == 1 {
                // 緑の位置: 横にある色と縦にある色
                let row = (5 * c - diag - (ww + ee) + 0.5 * (nn + ss) + 4 * (we + e)) / 8
                let col = (5 * c - diag - (nn + ss) + 0.5 * (ww + ee) + 4 * (n + so)) / 8
                return rowColor == 0 ? (row, c, col) : (col, c, row)
            }
            let g = (4 * c + 2 * (n + so + we + e) - (nn + ss + ww + ee)) / 8
            let other = (6 * c + 2 * diag - 1.5 * (nn + ss + ww + ee)) / 8
            return color == 0 ? (c, g, other) : (other, g, c)
        }
    }

    /// 各画素について (R, G, B) を求めて RGBA に並べる共通部分
    private static func interpolate(
        _ plane: [Float], _ w: Int, _ h: Int, _ pat: [Int], _ upper: [Float], _ lower: Float,
        _ f: (UnsafePointer<Float>, Int, Int, Int) -> (Float, Float, Float)
    ) -> [Float] {
        let (pad, s) = padded(plane, w, h)
        var out = [Float](repeating: 1, count: w * h * 4)
        pad.withUnsafeBufferPointer { src in
            out.withUnsafeMutableBufferPointer { dst in
                DispatchQueue.concurrentPerform(iterations: h) { y in
                    for x in 0..<w {
                        let pos = (y & 1) * 2 + (x & 1)
                        let color = pat[pos]
                        // 緑の画素の左右にある色(R か B)
                        let rowColor = pat[(y & 1) * 2 + ((x + 1) & 1)]
                        let center = src.baseAddress!.advanced(by: (y + 2) * s + x + 2)
                        let (r, g, b) = f(center, s, color, rowColor)
                        let o = (y * w + x) * 4
                        dst[o] = min(max(r, lower), upper[0])
                        dst[o + 1] = min(max(g, lower), upper[1])
                        dst[o + 2] = min(max(b, lower), upper[2])
                    }
                }
            }
        }
        return out
    }
}
