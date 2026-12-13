import SwiftUI

/// Button of the design system, identical to the web button: gradient pill, 44/36/52 pt high, 17 pt semibold
/// (docs/07-ux-ui.md §2.12, §3.1). The primary button does not use `.glassProminent`: glass is only for the chrome.
///
/// The pill's radius grows with Dynamic Type instead of following the height, so a label that wraps at the
/// accessibility sizes gets rounded corners rather than a capsule that cuts its first and last lines.
struct ToeflyButtonStyle: ButtonStyle {
    enum Variant { case primary, secondary, ghost, destructive }
    enum Size { case sm, md, lg }

    var variant: Variant = .primary
    var size: Size = .md
    var block = false

    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.colorScheme) private var colorScheme
    /// Half the height of one line of the label, which grows with Dynamic Type.
    @ScaledMetric(relativeTo: .subheadline) private var halfSmallLine: CGFloat = 10
    @ScaledMetric(relativeTo: .body) private var halfLine: CGFloat = 11

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(size == .sm ? .subheadline.weight(.semibold) : .body.weight(.semibold))
            .multilineTextAlignment(.center)
            .padding(.horizontal, horizontalPadding)
            .padding(.vertical, Space.s2)
            .frame(maxWidth: block ? .infinity : nil, minHeight: minHeight)
            .foregroundStyle(foreground)
            .background { background(pressed: configuration.isPressed) }
            .contentShape(shape)
            .shadow(color: shadowColor, radius: 7, y: 4)
            .scaleEffect(configuration.isPressed ? 0.98 : 1)
            .opacity(isEnabled ? 1 : 0.45)
            .animation(.linear(duration: 0.08), value: configuration.isPressed)
    }

    private var horizontalPadding: CGFloat {
        switch size {
        case .sm: 14
        case .md: 20
        case .lg: 24
        }
    }

    /// A pill while the label is one line, rounded corners once it wraps: the radius is half of a one-line button.
    private var shape: RoundedRectangle {
        let oneLine = (size == .sm ? halfSmallLine : halfLine) + Space.s2
        return RoundedRectangle(cornerRadius: max(oneLine, minHeight / 2), style: .circular)
    }

    private var minHeight: CGFloat {
        switch size {
        case .sm: 36
        case .md: 44
        case .lg: 52
        }
    }

    private var foreground: Color {
        switch variant {
        case .primary, .destructive: .white
        case .secondary: Color.toefly.accentOnSoft
        case .ghost: Color.toefly.link
        }
    }

    private var shadowColor: Color {
        guard variant == .primary, isEnabled else { return .clear }
        return colorScheme == .dark ? Color(hex: 0x04AC6A, opacity: 0.25) : Color(hex: 0x08945B, opacity: 0.35)
    }

    @ViewBuilder private func background(pressed: Bool) -> some View {
        switch variant {
        case .primary: shape.fill(pressed ? .buttonGradientHover : .buttonGradient)
        case .secondary: shape.fill(pressed ? Color.toefly.brand100 : Color.toefly.accentSoft)
        case .ghost: shape.fill(pressed ? Color.toefly.accentSoft : .clear)
        case .destructive: shape.fill(pressed ? Color(hex: 0xA82D24) : Color.toefly.dangerSolid)
        }
    }
}

extension ButtonStyle where Self == ToeflyButtonStyle {
    static func toefly(
        _ variant: ToeflyButtonStyle.Variant = .primary,
        size: ToeflyButtonStyle.Size = .md,
        block: Bool = false,
    ) -> ToeflyButtonStyle {
        ToeflyButtonStyle(variant: variant, size: size, block: block)
    }
}

/// Label with an optional leading SF Symbol and a spinner in the loading state (docs/07-ux-ui.md §3).
struct ButtonLabel: View {
    let title: String
    var systemImage: String?
    var isLoading = false

    var body: some View {
        HStack(spacing: Space.s2) {
            if isLoading {
                ProgressView().tint(.white).controlSize(.small)
            } else if let systemImage {
                Image(systemName: systemImage).accessibilityHidden(true)
            }
            Text(title)
        }
    }
}

/// Icon-only button with a 44 pt target and a mandatory label (docs/07-ux-ui.md §3.1 `icon`).
struct IconButton: View {
    let systemImage: String
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.body.weight(.medium))
                .foregroundStyle(Color.toefly.inkMuted)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(.rect)
        }
        .accessibilityLabel(label)
    }
}
