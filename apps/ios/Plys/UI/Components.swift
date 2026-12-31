import AVKit
import SwiftUI

/// An image of the server, or of a paired server for [source]; a plain surface while it loads or when it fails.
struct Poster: View {
    let path: String?
    var source: ServerRef? = nil
    var contentMode: ContentMode = .fill
    @Environment(AppModel.self) private var model

    var body: some View {
        ZStack {
            Plys.surface800
            if let path, let url = model.api.posterUrl(path, source: source) {
                AsyncImage(url: url, transaction: Transaction(animation: .easeOut(duration: 0.2))) { phase in
                    if let image = phase.image { image.resizable().aspectRatio(contentMode: contentMode) }
                }
            }
        }
        .clipped()
    }
}

/// The web's `UserAvatar`: the picture of the user, or their initial without one and until it is loaded.
struct Avatar: View {
    let user: User
    let size: CGFloat
    @Environment(AppModel.self) private var model

    var body: some View {
        ZStack {
            Plys.surface700
            if let path = user.avatarPath, let url = model.api.posterUrl(path) {
                AsyncImage(url: url) { phase in
                    // Original: a menu's label would otherwise tint the picture like a symbol.
                    if let image = phase.image { image.renderingMode(.original).resizable().aspectRatio(contentMode: .fill) } else { initial }
                }
            } else {
                initial
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
    }

    private var initial: some View {
        Text(user.name.trimmingCharacters(in: .whitespaces).prefix(1).uppercased())
            .font(.system(size: size * 0.45, weight: .semibold))
            .foregroundStyle(Plys.textStrong)
    }
}

/// A poster (2:3) or a thumbnail (16:9) with its title, mirroring the web's `PosterCard`: rounded artwork, a watched
/// check or the count of episodes left, and a resume bar. A long press offers to play it without opening it.
struct PosterTile: View {
    let title: String
    let image: String?
    var subtitle: String? = nil
    var source: ServerRef? = nil
    var landscape = false
    /// Shows an image that does not have the shape of the tile without cropping it.
    var whole = false
    /// Title logo, drawn at the bottom left over a dark gradient: `labelOnTop` leaves it the place.
    var logo: String? = nil
    var labelOnTop = false
    var progress: Double? = nil
    var watched = false
    var unwatched: Int? = nil
    var label: String? = nil
    var rating: Double? = nil
    /// The title of the open page: greyed out and not a link, like the web leaves it out of the links.
    var current = false
    var onPlay: (() -> Void)? = nil
    let onOpen: () -> Void
    @Environment(AppModel.self) private var model

    var body: some View {
        if current {
            content
        } else {
            Button(action: onOpen) { content }
                .buttonStyle(.plain)
                .contextMenu {
                    if let onPlay { Button(L("play"), systemImage: "play.fill", action: onPlay) }
                }
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 0) {
            artwork
                .aspectRatio(landscape ? 16 / 9 : 2 / 3, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: Plys.card, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: Plys.card, style: .continuous).strokeBorder(Plys.hairline, lineWidth: 1))
                .shadow(color: .black.opacity(0.35), radius: 4, y: 2)
            Text(title)
                .font(.plysBodyMedium.weight(.semibold))
                .foregroundStyle(current ? Plys.muted : Plys.text)
                .lineLimit(1)
                .padding(.top, 6)
            if (subtitle?.isEmpty == false) || (rating ?? 0) > 0 {
                HStack(spacing: 8) {
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle).font(.plysCaption).foregroundStyle(Plys.subtle).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    if let rating, rating > 0 { TmdbRating(rating: rating) }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var artwork: some View {
        ZStack {
            if let image {
                Poster(path: image, source: source, contentMode: whole ? .fit : .fill)
                    .grayscale(current ? 1 : 0)
                    .opacity(current ? 0.4 : 1)
            } else {
                LinearGradient(colors: [Plys.surface700, Plys.surface900], startPoint: .topLeading, endPoint: .bottomTrailing)
                    .overlay(Text(String(title.trimmingCharacters(in: .whitespaces).prefix(1)).uppercased().isEmpty ? "?" : String(title.trimmingCharacters(in: .whitespaces).prefix(1)).uppercased())
                        .font(.nunito(36, weight: .bold)).foregroundStyle(.white.opacity(0.2)))
                    .opacity(current ? 0.4 : 1)
            }
        }
        .overlay {
            if let logo, let url = model.api.posterUrl(logo, source: source) {
                GeometryReader { proxy in
                    ZStack(alignment: .bottomLeading) {
                        LinearGradient(stops: [.init(color: .clear, location: 0.35), .init(color: .black.opacity(0.35), location: 0.6),
                                               .init(color: .black.opacity(0.8), location: 1)], startPoint: .top, endPoint: .bottom)
                        AsyncImage(url: url) { phase in
                            if let image = phase.image { image.resizable().aspectRatio(contentMode: .fit) }
                        }
                        .frame(width: proxy.size.width * 0.55, height: proxy.size.height * 0.36, alignment: .bottomLeading)
                        .padding(.leading, 10).padding(.bottom, 13)
                    }
                }
            }
        }
        .overlay(alignment: labelOnTop ? .topLeading : .bottomLeading) {
            if let label {
                Text(label).font(.plysLabel.weight(.bold)).foregroundStyle(.white)
                    .padding(.horizontal, 6).padding(.vertical, 2)
                    .background(.black.opacity(0.65), in: RoundedRectangle(cornerRadius: 6))
                    .padding(8)
            }
        }
        .overlay(alignment: .topTrailing) {
            if let unwatched, unwatched > 0 {
                Text("\(unwatched)").font(.plysLabel.weight(.bold)).foregroundStyle(Plys.surface950)
                    .padding(.horizontal, 7).padding(.vertical, 1)
                    .background(Plys.accent500, in: RoundedRectangle(cornerRadius: 6))
                    .padding(8)
            } else if watched {
                Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)).foregroundStyle(Plys.accent300)
                    .frame(width: 26, height: 26).background(.black.opacity(0.6), in: Circle())
                    .padding(8)
            }
        }
        .overlay(alignment: .bottom) {
            if let progress, progress > 0 {
                GeometryReader { proxy in
                    ZStack(alignment: .leading) {
                        Color.black.opacity(0.6)
                        Plys.accent400.frame(width: proxy.size.width * min(max(progress, 0), 1))
                    }
                }
                .frame(height: 5)
            }
        }
    }
}

/// A catalog card: poster, year and, for a paired server's title, its server.
struct MediaCard: View {
    let card: ItemCard
    var current = false
    @Environment(AppModel.self) private var model

    var body: some View {
        PosterTile(title: card.title, image: card.posterUrl,
                   subtitle: [card.year.map(String.init), card.sources.first.flatMap { $0.serverName.isEmpty ? nil : $0.serverName }]
                       .compactMap { $0 }.joined(separator: " · "),
                   landscape: card.kind == "video", watched: card.watched, label: current ? L("this_movie") : nil,
                   current: current, onPlay: { model.play(card: card) }) {
            model.open(card: card)
        }
    }
}

struct TmdbRating: View {
    let rating: Double

    var body: some View {
        HStack(spacing: 5) {
            Image("TmdbLogo").resizable().aspectRatio(contentMode: .fit).frame(width: 20, height: 9)
                .accessibilityLabel("TMDB")
            Text(formatRating(rating)).font(.plysCaption).foregroundStyle(Plys.text)
        }
    }
}

/// IMDb's public rating out of 10, behind a yellow IMDb mark like the web's.
struct ImdbRating: View {
    let rating: Double

    var body: some View {
        HStack(spacing: 5) {
            Text("IMDb").font(.system(size: 11, weight: .black)).foregroundStyle(.black)
                .padding(.horizontal, 4)
                .background(Color(hex: 0xF5C518), in: RoundedRectangle(cornerRadius: 2))
            Text(formatRating(rating)).font(.plysCaption).foregroundStyle(Plys.text)
        }
    }
}

struct ErrorBanner: View {
    let message: String
    var retry: (() -> Void)? = nil

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "exclamationmark.circle").foregroundStyle(Plys.error)
            Text(message).font(.plysBodyMedium).foregroundStyle(Plys.error).frame(maxWidth: .infinity, alignment: .leading)
            if let retry {
                Button(action: retry) { Image(systemName: "arrow.clockwise") }
                    .buttonStyle(.plysIcon)
                    .accessibilityLabel(L("retry"))
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .background(Plys.error.opacity(0.1), in: RoundedRectangle(cornerRadius: Plys.card))
        .overlay(RoundedRectangle(cornerRadius: Plys.card).strokeBorder(Plys.error.opacity(0.3), lineWidth: 1))
    }
}

struct EmptyState: View {
    let message: String

    var body: some View {
        Text(message).font(.plysBody).foregroundStyle(Plys.muted)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(24)
            .overlay(RoundedRectangle(cornerRadius: Plys.card).strokeBorder(Plys.surface600, lineWidth: 1))
    }
}

struct RailTitle: View {
    let title: String

    var body: some View {
        Text(title).font(.plysSection).foregroundStyle(Plys.textStrong)
            .padding(.horizontal, Plys.gutter).padding(.top, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityAddTraits(.isHeader)
    }
}

/// A titled row swiped sideways.
struct Rail<Content: View>: View {
    let title: String
    var spacing: CGFloat = 12
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            RailTitle(title: title)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: spacing, content: content)
                    .padding(.horizontal, Plys.gutter).padding(.vertical, 8)
            }
        }
    }
}

/// Loading never moves the screen: a small spinner in the corner.
struct BusyIndicator: View {
    var body: some View {
        ProgressView().tint(Plys.accent400)
            .frame(width: 40, height: 40)
            .background(Plys.surface900.opacity(0.9), in: RoundedRectangle(cornerRadius: Plys.card))
            .padding(12)
    }
}

/// The brand mark and name, matching the web header.
struct Brand: View {
    var size: CGFloat = 40

    var body: some View {
        HStack(spacing: 10) {
            Image("BrandMark").resizable().frame(width: size, height: size).accessibilityHidden(true)
            Text(L("brand")).font(.nunito(size < 36 ? 22 : 26, weight: .heavy)).foregroundStyle(Plys.textStrong).lineLimit(1)
        }
    }
}

/// One entry of a choice list; the current one is checked. A [warning] shows a warning sign before the check.
struct ChoiceRow: View {
    let label: String
    let selected: Bool
    var enabled = true
    var warning: String? = nil
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Text(label).foregroundStyle(enabled ? Plys.text : Plys.subtle).lineLimit(2)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if let warning {
                    Image(systemName: "exclamationmark.triangle").foregroundStyle(Plys.warning).accessibilityLabel(warning)
                }
                Image(systemName: "checkmark").foregroundStyle(Plys.accent400).opacity(selected ? 1 : 0)
            }
            .contentShape(Rectangle())
        }
        .disabled(!enabled)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .listRowBackground(Plys.surface800)
    }
}

/// A sheet listing choices, with a close button.
struct ChoiceSheet<Content: View>: View {
    let title: String
    @ViewBuilder let content: () -> Content
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List { content() }
                .scrollContentBackground(.hidden)
                .background(Plys.surface900)
                .navigationTitle(title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(L("back")) { dismiss() } }
                }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Plys.surface900)
    }
}

/// A one-line search field in the colours of the web inputs, with a clear button once it holds text.
struct SearchField: View {
    @Binding var text: String
    let prompt: String
    var focused: FocusState<Bool>.Binding? = nil
    @FocusState private var ownFocus: Bool

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(Plys.muted)
            field
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Plys.muted) }
                    .accessibilityLabel(L("cancel"))
            }
        }
        .padding(.horizontal, 12)
        .frame(height: 46)
        .background(Plys.surface800, in: RoundedRectangle(cornerRadius: Plys.small))
        .overlay(RoundedRectangle(cornerRadius: Plys.small).strokeBorder(Plys.hairline, lineWidth: 1))
    }

    @ViewBuilder private var field: some View {
        let input = TextField("", text: $text, prompt: Text(prompt).foregroundStyle(Plys.muted))
            .font(.plysBodyMedium)
            .foregroundStyle(Plys.text)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .submitLabel(.search)
            .accessibilityLabel(prompt)
        if let focused { input.focused(focused) } else { input.focused($ownFocus) }
    }
}

/// The system's AirPlay picker: videos started while a device is picked play on it, the phone becoming its remote.
struct AirPlayButton: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.prioritizesVideoDevices = true
        view.tintColor = UIColor(Plys.text)
        view.activeTintColor = UIColor(Plys.accent400)
        return view
    }

    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {}
}
