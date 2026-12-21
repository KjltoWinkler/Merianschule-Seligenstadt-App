import SwiftUI

/// Wiederverwendbare Liquid-Glass-Komponenten.
/// Auf iOS 26+ (Xcode 26 / Swift 6.2+) wird Apples natives `.glassEffect(...)` genutzt.
/// Auf älteren SDKs/Systemen fällt der Style sauber auf `.ultraThinMaterial` zurück.
extension View {
    @ViewBuilder
    func liquidGlassCard(cornerRadius: CGFloat = 22) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self
                .glassEffect(.regular.interactive(), in: .rect(cornerRadius: cornerRadius))
        } else {
            self
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .stroke(Color.primary.opacity(0.08), lineWidth: 0.75)
                )
        }
        #else
        self
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(Color.primary.opacity(0.08), lineWidth: 0.75)
            )
        #endif
    }

    @ViewBuilder
    func liquidGlassCapsule(tint: Color? = nil, isProminent: Bool = false) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            if let tint {
                self.glassEffect(.regular.tint(isProminent ? tint : tint.opacity(0.35)).interactive(), in: .capsule)
            } else {
                self.glassEffect(.regular.interactive(), in: .capsule)
            }
        } else {
            self
                .background((tint ?? Color.primary).opacity(isProminent ? 0.92 : 0.12), in: Capsule())
        }
        #else
        self
            .background((tint ?? Color.primary).opacity(isProminent ? 0.92 : 0.12), in: Capsule())
        #endif
    }

    @ViewBuilder
    func liquidGlassTabBarBehavior() -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.tabBarMinimizeBehavior(.onScrollDown)
        } else {
            self
        }
        #else
        self
        #endif
    }
}

/// Dezenter Hintergrundverlauf, damit Liquid Glass sichtbar Licht & Farbe bricht.
struct MerianGlassBackground: View {
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        ZStack {
            LinearGradient(
                colors: colorScheme == .dark
                    ? [Color(red: 0.06, green: 0.11, blue: 0.08), Color(red: 0.04, green: 0.06, blue: 0.08)]
                    : [Color(red: 0.93, green: 0.97, blue: 0.94), Color(red: 0.95, green: 0.96, blue: 0.99)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            Circle()
                .fill(MerianTheme.accent.opacity(colorScheme == .dark ? 0.34 : 0.28))
                .frame(width: 300, height: 300)
                .blur(radius: 75)
                .offset(x: -110, y: -250)
            Circle()
                .fill(Color.teal.opacity(colorScheme == .dark ? 0.24 : 0.20))
                .frame(width: 280, height: 280)
                .blur(radius: 80)
                .offset(x: 130, y: 180)
            Circle()
                .fill(Color.mint.opacity(colorScheme == .dark ? 0.14 : 0.16))
                .frame(width: 240, height: 240)
                .blur(radius: 70)
                .offset(x: -80, y: 310)
        }
        .ignoresSafeArea()
    }
}

enum MerianTheme {
    /// Primärfarbe der Merianschule Seligenstadt App (#395A3C)
    static let accent = Color(red: 0.224, green: 0.353, blue: 0.235)
    static let accentLight = Color(red: 0.34, green: 0.56, blue: 0.37)
}
