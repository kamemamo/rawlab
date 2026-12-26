import DecoderKit
import SwiftUI

/// 調整できる項目。範囲は Mac 版と同じ(色温度の上限だけは、補正が効く所で止める)
enum Param: String, Identifiable {
    case exposure = "露出", contrast = "コントラスト", temperature = "色温度", tint = "色かぶり"
    case highlights = "ハイライト", shadows = "シャドウ", saturation = "彩度", vibrance = "自然な彩度"

    var id: String { rawValue }
    var title: String { rawValue }

    var keyPath: WritableKeyPath<DevelopSettings, Double> {
        switch self {
        case .exposure: \.exposure
        case .temperature: \.temperature
        case .tint: \.tint
        case .contrast: \.contrast
        case .highlights: \.highlights
        case .shadows: \.shadows
        case .saturation: \.saturation
        case .vibrance: \.vibrance
        }
    }

    var range: ClosedRange<Double> {
        switch self {
        case .exposure: -2.5...2.5
        // +4500 を超えると、Core Image は色かぶりも含めて補正を何もしなくなる
        case .temperature: -5000...4500
        case .tint: -60...60
        case .highlights: 0...1
        default: -1...1
        }
    }

    /// 値を丸める単位
    var step: Double {
        switch self {
        case .exposure: 0.05
        case .temperature: 50
        case .tint: 1
        default: 0.01
        }
    }

    /// step の単位に丸め、範囲に収める
    func rounded(_ v: Double) -> Double {
        let r = min(max((v / step).rounded() * step, range.lowerBound), range.upperBound)
        return r == 0 ? 0 : r
    }

    /// 円弧の目盛り 1 本あたりの値と、数字を付ける間隔(本数)
    var tick: (interval: Double, labelEvery: Int) {
        switch self {
        case .exposure: (0.1, 5)
        case .temperature: (100, 5)
        case .tint: (2, 5)
        default: (0.05, 4)
        }
    }

    func text(_ v: Double) -> String {
        switch self {
        case .exposure: String(format: "%+.2f EV", v)
        case .temperature: String(format: "%+.0f K", v)
        case .tint: String(format: "%+.0f", v)
        case .highlights: String(format: "%.2f", v)
        default: String(format: "%+.2f", v)
        }
    }

    /// 円弧の目盛りの数字
    func tickText(_ v: Double) -> String {
        if abs(v) < 1e-6 { return "0" }
        switch self {
        case .temperature, .tint: return String(format: "%+.0f", v)
        case .highlights: return String(format: "%.1f", v)
        default: return String(format: "%+.1f", v)
        }
    }

    /// 色が変わる項目は、どちらへ回すかがわかるように目盛りに色を付ける
    func tickColor(_ v: Double) -> Color {
        switch self {
        case .tint: v < -0.5 ? .green : v > 0.5 ? Color(red: 1, green: 0.35, blue: 1) : .white
        case .temperature: v < -1 ? Color(red: 0.45, green: 0.7, blue: 1) : v > 1 ? .orange : .white
        default: .white
        }
    }
}

/// 操作の組。左右の円弧に、1 組の項目を割り当てる。カーブだけは、円弧でグラフの上の点を動かす
enum ParamGroup: String, CaseIterable, Identifiable {
    case light = "明るさ", color = "色", tone = "階調", saturation = "彩度", curve = "カーブ"

    var id: String { rawValue }

    /// よく使うほうを、右の親指で回せる右に置く
    var params: (left: Param, right: Param)? {
        switch self {
        case .light: (.contrast, .exposure)
        case .color: (.tint, .temperature)
        case .tone: (.shadows, .highlights)
        case .saturation: (.vibrance, .saturation)
        case .curve: nil
        }
    }

    /// 調整してあるか
    func isChanged(_ s: DevelopSettings) -> Bool {
        guard let params else { return !s.curve.isEmpty }
        return s[keyPath: params.left.keyPath] != 0 || s[keyPath: params.right.keyPath] != 0
    }
}
