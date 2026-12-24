import Foundation

// 自前デコーダーで読んだ NEF の画素を、そのまま非圧縮の DNG に書き直す。
// ストアの画面写真に使う、公開してよい見本(raw.pixls.us の CC0 の NEF)を Android 版で開くための道具。
let args = CommandLine.arguments
let nef = try NikonNEF(data: Data(contentsOf: URL(fileURLWithPath: args[1])))
let pixels = try nef.decode()
guard let color = CameraColor.matrices[nef.model.uppercased()], let wb = nef.asShotRB else {
    fatalError("色の値がない機種です: \(nef.model)")
}

func u16(_ v: Int) -> Data { withUnsafeBytes(of: UInt16(v).littleEndian) { Data($0) } }
func u32(_ v: Int) -> Data { withUnsafeBytes(of: UInt32(bitPattern: Int32(v)).littleEndian) { Data($0) } }
typealias Tag = (tag: Int, type: Int, count: Int, data: Data)
func short(_ t: Int, _ v: Int...) -> Tag { (t, 3, v.count, v.map(u16).reduce(Data(), +)) }
func long(_ t: Int, _ v: Int) -> Tag { (t, 4, 1, u32(v)) }
func byte(_ t: Int, _ v: Int...) -> Tag { (t, 1, v.count, Data(v.map { UInt8($0) })) }
func text(_ t: Int, _ s: String) -> Tag { (t, 2, s.utf8.count + 1, Data(s.utf8) + [0]) }
func ratio(_ t: Int, _ type: Int, _ v: [Double], _ d: Int) -> Tag {
    (t, type, v.count, v.map { u32(Int(($0 * Double(d)).rounded())) + u32(d) }.reduce(Data(), +))
}
/// IFD を書く。4 バイトに入らない値は、すぐ後ろに並べる
func ifd(_ tags: [Tag], at start: Int) -> Data {
    var head = u16(tags.count), tail = Data()
    let tailStart = start + 2 + tags.count * 12 + 4
    for t in tags.sorted(by: { $0.tag < $1.tag }) {
        head += u16(t.tag) + u16(t.type) + u32(t.count)
        if t.data.count <= 4 {
            head += t.data + Data(count: 4 - t.data.count)
        } else {
            head += u32(tailStart + tail.count)
            tail += t.data
            if tail.count % 2 == 1 { tail.append(0) }
        }
    }
    return head + u32(0) + tail
}

let e = nef.exif
let exif = ifd([
    ratio(33434, 5, [e.exposureTime], 1_000_000), ratio(33437, 5, [e.fNumber], 100),
    short(34855, Int(e.iso)), ratio(37386, 5, [e.focalLength], 100),
    text(36867, e.dateTimeOriginal ?? ""),
], at: 8)
let main = 8 + exif.count
let black = nef.blackLevel ?? [0, 0, 0, 0]
let bits = nef.bitsPerSample
func tags(_ offset: Int) -> [Tag] {
    [
        long(254, 0), long(256, nef.width), long(257, nef.height), short(258, 16), short(259, 1), short(262, 32803),
        text(271, nef.make), text(272, nef.model), long(273, offset), short(274, nef.orientation), short(277, 1),
        long(278, nef.height), long(279, pixels.count * 2), short(33421, 2, 2),
        byte(33422, nef.cfa[0], nef.cfa[1], nef.cfa[2], nef.cfa[3]), long(34665, 8),
        byte(50706, 1, 4, 0, 0), byte(50707, 1, 1, 0, 0), text(50708, nef.model),
        short(50714, black[0] >> max(0, 14 - bits)), long(50717, (1 << bits) - 1),
        ratio(50721, 10, color.map { $0 / 10000 }, 10000),
        ratio(50728, 5, [1 / wb.r, 1, 1 / wb.b], 1_000_000), short(50778, 21),
    ]
}
let offset = main + ifd(tags(0), at: main).count
var out = Data("II".utf8) + u16(42) + u32(main) + exif + ifd(tags(offset), at: main)
out += pixels.withUnsafeBytes { Data($0) }
try out.write(to: URL(fileURLWithPath: args[2]))
print("\(nef.model) \(nef.width)×\(nef.height) 黒 \(black) WB \(wb)")
