import SwiftUI

struct WordbookTheme {
    let scheme: ColorScheme
    private var isDark: Bool { scheme == .dark }

    var page: Color { shade(0xFAF9FC, 0x201B25) }
    var sidebar: Color { shade(0xF1EDF5, 0x2B2333) }
    var surface: Color { shade(0xFFFFFF, 0x2B2531) }
    var ink: Color { shade(0x26202D, 0xF6EEF9) }
    var muted: Color { shade(0x60576B, 0xC2B6CD) }
    var line: Color { shade(0xE4DDEB, 0x40364A) }
    var accent: Color { shade(0x61457B, 0xDDC3F5) }
    var accentInk: Color { shade(0xFFFFFF, 0x271533) }
    var selected: Color { shade(0xE8DEF2, 0x443251) }
    var familiar: Color { shade(0x276146, 0x9AD7B3) }
    var unfamiliar: Color { shade(0x855024, 0xF1C38C) }
    var categoryBlue: Color { shade(0x365B89, 0xA7C9F5) }

    private func shade(_ light: UInt32, _ dark: UInt32) -> Color {
        let hex = isDark ? dark : light
        return Color(red: Double((hex >> 16) & 255) / 255,
                     green: Double((hex >> 8) & 255) / 255,
                     blue: Double(hex & 255) / 255)
    }
}

struct WordbookPrimaryButton: ButtonStyle {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        let theme = WordbookTheme(scheme: scheme)
        configuration.label
            .font(.system(size: 13, weight: .semibold))
            .foregroundStyle(theme.accentInk)
            .padding(.horizontal, 14)
            .frame(minHeight: 34)
            .background(theme.accent, in: RoundedRectangle(cornerRadius: 8))
            .opacity(isEnabled ? (configuration.isPressed ? 0.78 : 1) : 0.42)
    }
}
