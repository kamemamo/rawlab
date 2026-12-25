import Foundation

/// DNG の FixVignetteRadial(OpcodeList の命令 3)。レンズの周辺減光を、中心からの距離に応じた倍率で補正する。
/// 倍率 = 1 + k0·r² + k1·r⁴ + k2·r⁶ + k3·r⁸ + k4·r¹⁰(r は中心から最も遠い角までの距離を 1 とする)
struct Vignette {
    let k: [Double]
    /// 補正の中心(画像に対する割合、左上原点)
    let cx: Double
    let cy: Double

    /// OpcodeList のデータから探す。命令の並びは、ファイルのバイト順に関係なくビッグエンディアン
    init?(opcodeList data: Data) {
        let b = [UInt8](data)
        func u32(_ i: Int) -> Int { b[i..<(i + 4)].reduce(0) { $0 << 8 | Int($1) } }
        func f64(_ i: Int) -> Double {
            Double(bitPattern: b[i..<(i + 8)].reduce(UInt64(0)) { $0 << 8 | UInt64($1) })
        }
        guard b.count >= 4 else { return nil }
        var p = 4
        for _ in 0..<min(u32(0), 64) {
            guard p + 16 <= b.count else { return nil }
            let id = u32(p), size = u32(p + 12)
            p += 16
            guard p + size <= b.count else { return nil }
            if id == 3, size >= 56 {
                let v = (0..<7).map { f64(p + $0 * 8) }
                guard v.allSatisfy(\.isFinite) else { return nil }
                k = Array(v[0..<5])
                cx = v[5]
                cy = v[6]
                return
            }
            p += size
        }
        return nil
    }

    /// 向きを直す前の RGBA(リニア)にかける
    func apply(_ rgba: inout [Float], _ w: Int, _ h: Int) {
        let x0 = cx * Double(w - 1), y0 = cy * Double(h - 1)
        let mx = max(x0, Double(w - 1) - x0), my = max(y0, Double(h - 1) - y0)
        let norm = 1 / max(mx * mx + my * my, 1)
        let k = self.k.map(Float.init)
        rgba.withUnsafeMutableBufferPointer { p in
            DispatchQueue.concurrentPerform(iterations: h) { y in
                let dy = Double(y) - y0
                for x in 0..<w {
                    let dx = Double(x) - x0
                    let r2 = Float((dx * dx + dy * dy) * norm)
                    let gain = 1 + r2 * (k[0] + r2 * (k[1] + r2 * (k[2] + r2 * (k[3] + r2 * k[4]))))
                    let o = (y * w + x) * 4
                    p[o] *= gain
                    p[o + 1] *= gain
                    p[o + 2] *= gain
                }
            }
        }
    }
}
