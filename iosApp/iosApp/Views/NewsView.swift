import SwiftUI
import Shared

struct NewsView: View {
    @State private var items: [NewsItem] = []
    @State private var selectedItem: NewsItem?

    var body: some View {
        NavigationStack {
            ZStack {
                MerianGlassBackground()

                ScrollView {
                    LazyVStack(spacing: 12) {
                        if items.isEmpty {
                            ProgressView("Lade Neuigkeiten …")
                                .padding(.top, 50)
                        } else {
                            ForEach(items, id: \.id) { item in
                                Button {
                                    selectedItem = item
                                } label: {
                                    NewsGlassCard(item: item)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 24)
                }
                .refreshable {
                    refresh(force: true)
                }
            }
            .navigationTitle("Aktuelles")
            .sheet(item: Binding(
                get: { selectedItem.map(IdentifiableNews.init) },
                set: { selectedItem = $0?.item }
            )) { wrapper in
                NewsDetailSheet(item: wrapper.item)
            }
            .task {
                if items.isEmpty {
                    items = IosDataBridge.shared.getCurrentNews()
                    refresh(force: false)
                }
            }
        }
    }

    private func refresh(force: Bool) {
        IosDataBridge.shared.loadNews(forceRefresh: force) { updated in
            self.items = updated
        }
    }
}

private struct IdentifiableNews: Identifiable {
    let item: NewsItem
    var id: String { item.id }
}

private struct NewsGlassCard: View {
    let item: NewsItem

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                if !item.dateText.isEmpty {
                    Text(item.dateText)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(MerianTheme.accent)
                        .padding(.horizontal, 9)
                        .padding(.vertical, 4)
                        .liquidGlassCapsule(tint: MerianTheme.accent)
                }
                Spacer()
                Text(item.author)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Text(item.title)
                .font(.headline)
                .foregroundStyle(.primary)

            if !item.description_.isEmpty {
                Text(item.description_)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(3)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .liquidGlassCard(cornerRadius: 20)
    }
}

private struct NewsDetailSheet: View {
    let item: NewsItem
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if !item.dateText.isEmpty {
                        Text("\(item.dateText) · \(item.author)")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    Text(item.description_)
                        .font(.body)
                }
                .padding()
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .navigationTitle(item.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig") { dismiss() }
                }
            }
        }
    }
}
