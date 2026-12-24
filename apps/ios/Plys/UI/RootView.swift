import SwiftUI

/// The splash while a stored session is restored, then the sign-in form or the tabs; the player covers everything.
struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        ZStack {
            Plys.surface950.ignoresSafeArea()
            switch model.phase {
            case .splash: SplashView().transition(.opacity)
            case .login: LoginView().transition(.opacity)
            case .main: MainTabs().transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.32), value: model.phase)
        .task { await model.restore() }
        .fullScreenCover(item: $model.playback) { start in
            PlayerScreen(start: start).environment(model)
        }
        .preferredColorScheme(.dark)
        .tint(Plys.accent400)
    }
}

/// The brand on the sign-in backdrop while the stored session is restored: no form flashes before the home screen.
struct SplashView: View {
    var body: some View {
        GeometryReader { proxy in
            let compact = proxy.size.height < 500
            let logo = compact ? min(proxy.size.height * 0.38, 184) : 184
            ZStack {
                LinearGradient(colors: [Color(hex: 0x071A2C), Color(hex: 0x0B2A47), Color(hex: 0x06182A)], startPoint: .top, endPoint: .bottom)
                RadialGradient(colors: [Color(hex: 0x1B5A83).opacity(0.72), Color(hex: 0x0B2A47).opacity(0.18), .clear],
                               center: .center, startRadius: 0, endRadius: max(proxy.size.width, proxy.size.height) * 0.75)
                Image("SplashWave").resizable().frame(height: proxy.size.height * 0.32)
                    .scaleEffect(y: -1)
                    .mask(LinearGradient(colors: [.white.opacity(0.08), .white, .white.opacity(0.08)], startPoint: .leading, endPoint: .trailing))
                    .frame(maxHeight: .infinity, alignment: .top)
                Ellipse()
                    .fill(RadialGradient(colors: [Color(hex: 0x62C9FA).opacity(0.7), Color(hex: 0x1787C3).opacity(0.25), .clear], center: .center, startRadius: 0, endRadius: 90))
                    .frame(width: 180, height: 29)
                    .offset(y: logo * 82 / 184)
                Image("BrandMark").resizable().frame(width: logo, height: logo).accessibilityHidden(true)
                VStack(spacing: compact ? 8 : 12) {
                    Text(L("brand")).font(.nunito(compact ? 32 : 48, weight: .heavy)).foregroundStyle(Color(hex: 0xF4FAFF))
                    Text(L("splash_tagline")).font(.nunito(compact ? 17 : 21, weight: .semibold)).foregroundStyle(Color(hex: 0xC0D8E8))
                }
                .offset(y: logo / 2 + (compact ? 12 : 16) + 40)
            }
            .ignoresSafeArea()
        }
    }
}

/// The web's sign-in card, centred on the brand: one column of fields, as wide as the screen allows.
struct LoginView: View {
    @Environment(AppModel.self) private var model
    @State private var server = ServerAddress()
    @State private var username = ""
    // Never kept anywhere: cleared as soon as it is sent.
    @State private var password = ""
    @FocusState private var focus: Field?

    private enum Field { case server, username, password }

    private var canSignIn: Bool {
        !model.busy && !server.url.isEmpty && !username.trimmingCharacters(in: .whitespaces).isEmpty && !password.isEmpty
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Brand()
                Text(L("sign_in_title")).font(.plysBody).foregroundStyle(Plys.muted)
                if let error = model.error {
                    Text(errorMessage(error)).font(.plysBodyMedium).foregroundStyle(Plys.error)
                }
                HStack(spacing: 8) {
                    Button { server.scheme = server.scheme.toggled } label: {
                        Text(server.scheme.prefix).font(.system(.body, design: .monospaced)).lineLimit(1).fixedSize()
                            .frame(maxHeight: .infinity)
                    }
                    .buttonStyle(.plys)
                    .disabled(model.busy)
                    .accessibilityLabel(L("server_scheme"))
                    .accessibilityValue(server.scheme == .https ? "HTTPS" : "HTTP")
                    field(L("server"), text: Binding(get: { server.address }, set: { server = server.edit($0) }), field: .server)
                        .keyboardType(.URL)
                        .submitLabel(.next)
                }
                // The picker stretches to the height of the field.
                .fixedSize(horizontal: false, vertical: true)
                field(L("username"), text: $username, field: .username)
                    .textContentType(.username)
                    .submitLabel(.next)
                SecureField("", text: $password, prompt: Text(L("password")).foregroundStyle(Plys.muted))
                    .textContentType(.password)
                    .focused($focus, equals: .password)
                    .submitLabel(.go)
                    .modifier(LoginFieldStyle(focused: focus == .password))
                    .accessibilityLabel(L("password"))
                HStack(spacing: 8) {
                    Image(systemName: "lock").font(.footnote).foregroundStyle(Plys.subtle)
                    Text(L("http_warning")).font(.plysCaption).foregroundStyle(Plys.subtle)
                }
                Button(action: signIn) {
                    HStack {
                        if model.busy { ProgressView().tint(Plys.surface950) }
                        Text(L("sign_in")).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.plysPrimary)
                .disabled(!canSignIn)
            }
            .padding(.horizontal, 24).padding(.vertical, 28)
            .frame(maxWidth: 560)
            .background(Plys.surface900.opacity(0.85), in: RoundedRectangle(cornerRadius: Plys.large))
            .overlay(RoundedRectangle(cornerRadius: Plys.large).strokeBorder(Plys.hairline, lineWidth: 1))
            .padding(16)
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaPadding(.vertical, 40)
        .background(RadialGradient(colors: [Plys.accent600.opacity(0.18), Plys.surface950], center: .center, startRadius: 0, endRadius: 700).ignoresSafeArea())
        .onAppear { if server.address.isEmpty { server = ServerAddress.from(model.api.savedServer) } }
        .onSubmit {
            switch focus {
            case .server: focus = .username
            case .username: focus = .password
            default: if canSignIn { signIn() }
            }
        }
    }

    private func field(_ label: String, text: Binding<String>, field: Field) -> some View {
        TextField("", text: text, prompt: Text(label).foregroundStyle(Plys.muted))
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .focused($focus, equals: field)
            .modifier(LoginFieldStyle(focused: focus == field))
            .accessibilityLabel(label)
    }

    private func signIn() {
        focus = nil
        let values = (server.url, username.trimmingCharacters(in: .whitespaces), password)
        password = ""
        Task { await model.login(server: values.0, username: values.1, password: values.2) }
    }
}

private struct LoginFieldStyle: ViewModifier {
    let focused: Bool

    func body(content: Content) -> some View {
        content
            .font(.plysBody)
            .foregroundStyle(Plys.text)
            .padding(.horizontal, 14).frame(height: 52)
            .background(focused ? Plys.surface800 : Plys.surface800.opacity(0.5), in: RoundedRectangle(cornerRadius: Plys.small))
            .overlay(RoundedRectangle(cornerRadius: Plys.small).strokeBorder(focused ? Plys.accent400 : Plys.surface600, lineWidth: focused ? 2 : 1))
    }
}
