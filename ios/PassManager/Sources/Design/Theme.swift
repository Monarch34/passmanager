import SwiftUI
import PassManagerKit

/// Copied by hand from `core/design`'s `Palette`; Swift cannot read a Kotlin constant.
enum Palette {
    static let background = dynamic(light: 0xF7F7F8, dark: 0x0F1011)
    static let surface = dynamic(light: 0xFFFFFF, dark: 0x17181A)
    static let surfaceVariant = dynamic(light: 0xEDEEF0, dark: 0x222326)

    static let onSurface = dynamic(light: 0x16181B, dark: 0xECEDEE)
    static let onSurfaceVariant = dynamic(light: 0x4F535A, dark: 0x9FA2A8)
    /// `Palette.LIGHT_OUTLINE_VARIANT` / `DARK_OUTLINE_VARIANT`.
    static let outline = dynamic(light: 0xDCDEE2, dark: 0x2A2B2E)

    static let primary = dynamic(light: 0x0D6B64, dark: 0x45C4B0)
    static let onPrimary = dynamic(light: 0xFFFFFF, dark: 0x00201B)

    static let error = dynamic(light: 0xB42318, dark: 0xF28B82)

    static func category(_ category: ItemCategory) -> Color {
        switch category {
        case .card: return dynamic(light: 0xB45309, dark: 0xFCD34D)
        case .note: return dynamic(light: 0x7C3AED, dark: 0xC4B5FD)
        case .identity: return dynamic(light: 0x0284C7, dark: 0x7DD3FC)
        case .bank: return dynamic(light: 0x15803D, dark: 0x86EFAC)
        default: return primary
        }
    }

    private static func dynamic(light: Int, dark: Int) -> Color {
        Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: dark) : UIColor(rgb: light) })
    }
}

private extension UIColor {
    convenience init(rgb: Int) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255,
            green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: 1
        )
    }
}

enum Metrics {
    static let card: CGFloat = 20
    static let field: CGFloat = 12
    static let pill: CGFloat = 100
}

extension ItemCategory {
    var label: String {
        switch self {
        case .card: return "Card"
        case .note: return "Note"
        case .identity: return "Identity"
        case .bank: return "Bank"
        default: return "Login"
        }
    }

    var symbol: String {
        switch self {
        case .card: return "creditcard.fill"
        case .note: return "note.text"
        case .identity: return "person.text.rectangle.fill"
        case .bank: return "building.columns.fill"
        default: return "key.fill"
        }
    }
}

struct PanelCard<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.surface)
            .clipShape(RoundedRectangle(cornerRadius: Metrics.card, style: .continuous))
    }
}

struct PanelField: View {
    let label: String
    @Binding var text: String
    var secure: Bool = false
    var multiline: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(.footnote)
                .foregroundStyle(Palette.onSurfaceVariant)
            Group {
                if secure {
                    SecureField("", text: $text)
                } else if multiline {
                    TextField("", text: $text, axis: .vertical)
                        .lineLimit(3...12)
                        .autocorrectionDisabled()
                } else {
                    TextField("", text: $text)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                }
            }
            .foregroundStyle(Palette.onSurface)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .overlay(
            RoundedRectangle(cornerRadius: Metrics.field, style: .continuous)
                .stroke(Palette.outline, lineWidth: 1)
        )
    }
}

struct PillButton: View {
    let title: String
    var enabled: Bool = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.body.weight(.semibold))
                .frame(maxWidth: .infinity)
                .padding(.vertical, 14)
        }
        .background(enabled ? Palette.primary : Palette.outline)
        .foregroundStyle(Palette.onPrimary)
        .clipShape(RoundedRectangle(cornerRadius: Metrics.pill, style: .continuous))
        .disabled(!enabled)
    }
}
