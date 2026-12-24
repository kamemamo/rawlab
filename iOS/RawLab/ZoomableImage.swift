import SwiftUI
import UIKit

/// 指で広げて拡大できる画像。2 回タップで拡大と全体表示を切り替える
struct ZoomableImage: UIViewRepresentable {
    let image: UIImage
    /// 色を比べる所(画像に対する割合)。nil なら丸を出さない
    var marker: CGPoint?
    /// 1 回タップした所(画像に対する割合)
    var onTap: ((CGPoint) -> Void)?

    func makeUIView(context: Context) -> ZoomScrollView { ZoomScrollView() }
    func updateUIView(_ view: ZoomScrollView, context: Context) {
        view.onTap = onTap
        view.marker = marker
        view.show(image)
    }
}

final class ZoomScrollView: UIScrollView, UIScrollViewDelegate {
    private let imageView = UIImageView()
    private let markerView = UIView()
    private var laidOut = CGSize.zero
    var marker: CGPoint? { didSet { if marker != oldValue { placeMarker() } } }
    var onTap: ((CGPoint) -> Void)? { didSet { singleTap.isEnabled = onTap != nil } }
    private lazy var singleTap = UITapGestureRecognizer(target: self, action: #selector(tapped))

    init() {
        super.init(frame: .zero)
        delegate = self
        maximumZoomScale = 6
        showsVerticalScrollIndicator = false
        showsHorizontalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        imageView.contentMode = .scaleAspectFit
        addSubview(imageView)
        let tap = UITapGestureRecognizer(target: self, action: #selector(doubleTapped))
        tap.numberOfTapsRequired = 2
        addGestureRecognizer(tap)
        // 拡大の 2 回タップで、比べる所まで動かさない
        singleTap.require(toFail: tap)
        singleTap.isEnabled = false
        addGestureRecognizer(singleTap)

        markerView.bounds.size = CGSize(width: 26, height: 26)
        markerView.layer.cornerRadius = 13
        markerView.layer.borderWidth = 2
        markerView.layer.borderColor = UIColor.white.cgColor
        markerView.layer.shadowOpacity = 0.7
        markerView.layer.shadowRadius = 1
        markerView.layer.shadowOffset = .zero
        markerView.isUserInteractionEnabled = false
        markerView.isHidden = true
        addSubview(markerView)
    }

    required init?(coder: NSCoder) { fatalError() }

    func show(_ image: UIImage) {
        let sameShape = imageView.image?.size == image.size
        imageView.image = image
        // 調整中は拡大した位置を保つ。形が変わったとき(トリミングなど)だけ全体に戻す
        if !sameShape {
            laidOut = .zero
            setNeedsLayout()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let size = imageView.image?.size, bounds.width > 0, bounds.height > 0 else { return }
        if laidOut != bounds.size {
            laidOut = bounds.size
            zoomScale = 1
            let k = min(bounds.width / size.width, bounds.height / size.height)
            imageView.frame = CGRect(x: 0, y: 0, width: size.width * k, height: size.height * k)
            contentSize = imageView.frame.size
        }
        center()
    }

    private func center() {
        let x = max((bounds.width - contentSize.width) / 2, 0), y = max((bounds.height - contentSize.height) / 2, 0)
        contentInset = UIEdgeInsets(top: y, left: x, bottom: y, right: x)
        placeMarker()
    }

    /// 丸は拡大しても同じ大きさのまま、写真の同じ所に付いていく
    private func placeMarker() {
        markerView.isHidden = marker == nil
        guard let marker else { return }
        let f = imageView.frame
        markerView.center = CGPoint(x: f.minX + marker.x * f.width, y: f.minY + marker.y * f.height)
    }

    @objc private func tapped(_ tap: UITapGestureRecognizer) {
        let p = tap.location(in: self), f = imageView.frame
        guard f.width > 0, f.height > 0, f.contains(p) else { return }
        onTap?(CGPoint(x: (p.x - f.minX) / f.width, y: (p.y - f.minY) / f.height))
    }

    func viewForZooming(in scrollView: UIScrollView) -> UIView? { imageView }
    func scrollViewDidZoom(_ scrollView: UIScrollView) { center() }

    @objc private func doubleTapped(_ tap: UITapGestureRecognizer) {
        if zoomScale > 1 {
            setZoomScale(1, animated: true)
        } else {
            let p = tap.location(in: imageView)
            let size = CGSize(width: bounds.width / 3, height: bounds.height / 3)
            zoom(to: CGRect(x: p.x - size.width / 2, y: p.y - size.height / 2, width: size.width, height: size.height), animated: true)
        }
    }
}
