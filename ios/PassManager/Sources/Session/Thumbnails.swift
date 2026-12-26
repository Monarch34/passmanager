import PassManagerKit
import UIKit

/// A small picture of an attached image. It is stored in the attachment's sealed header, so a list can
/// be drawn without opening the attachments.
enum Thumbnails {

    /// Pixels on the longer side.
    private static let maxEdge: CGFloat = 192

    /// Nil when the bytes are not an image, or when no small enough version could be made.
    static func of(_ data: Data) -> Data? {
        guard let image = UIImage(data: data) else { return nil }

        let longest = max(image.size.width, image.size.height)
        let scale = longest > maxEdge ? maxEdge / longest : 1
        let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)

        let renderer = UIGraphicsImageRenderer(size: size, format: .init())
        let scaled = renderer.image { _ in image.draw(in: CGRect(origin: .zero, size: size)) }

        // Each step down is smaller; an attachment is still attached when none fits.
        let limit = Int(VaultSession.companion.MaxThumbnailSize)
        for quality in [0.55, 0.4, 0.25] {
            if let encoded = scaled.jpegData(compressionQuality: quality), encoded.count <= limit {
                return encoded
            }
        }
        return nil
    }
}
