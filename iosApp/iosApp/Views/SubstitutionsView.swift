import SwiftUI
import Shared

struct SubstitutionsView: View {
    @State private var entries: [SubstitutionEntry] = []
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var searchText = ""
    @State private var selectedEntry: SubstitutionEntry?
    @State private var showOnlyMarked = false

    private var filteredEntries: [SubstitutionEntry] {
        entries.filter { entry in
            let matchesMarked = !showOnlyMarked || entry.isMarked
            let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let matchesSearch = query.isEmpty
                || entry.subject.lowercased().contains(query)
                || entry.className.lowercased().contains(query)
                || entry.details.lowercased().contains(query)
                || entry.type.lowercased().contains(query)
            return matchesMarked && matchesSearch
        }
    }

    var body: some View {
        NavigationStack {
            ZStack {
                MerianGlassBackground()

                ScrollView {
                    LazyVStack(spacing: 12) {
                        if let errorMessage {
                            Text(errorMessage)
                                .font(.footnote)
                                .foregroundStyle(.red)
                                .padding()
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .liquidGlassCard(cornerRadius: 16)
                        }

                        if filteredEntries.isEmpty && !isLoading {
                            ContentUnavailableView(
                                "Keine Einträge",
                                systemImage: "checkmark.circle",
                                description: Text("Für deine aktuelle Auswahl liegen keine Vertretungen vor.")
                            )
                            .padding(.top, 40)
                        } else {
                            ForEach(filteredEntries, id: \.id) { entry in
                                Button {
                                    selectedEntry = entry
                                } label: {
                                    SubstitutionGlassCard(entry: entry)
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
                    await refresh(force: true)
                }
            }
            .navigationTitle("Vertretungen")
            .searchable(text: $searchText, prompt: "Fach, Klasse oder Lehrkraft")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showOnlyMarked.toggle()
                    } label: {
                        Image(systemName: showOnlyMarked ? "star.fill" : "star")
                            .foregroundStyle(showOnlyMarked ? .yellow : MerianTheme.accent)
                    }
                    .accessibilityLabel("Nur markierte anzeigen")
                }
            }
            .sheet(item: Binding(
                get: { selectedEntry.map(IdentifiableSubstitution.init) },
                set: { selectedEntry = $0?.entry }
            )) { wrapper in
                SubstitutionDetailSheet(entry: wrapper.entry)
            }
            .task {
                if entries.isEmpty {
                    entries = IosDataBridge.shared.getInitialSubstitutions()
                    await refresh(force: false)
                }
            }
        }
    }

    private func refresh(force: Bool) async {
        isLoading = true
        errorMessage = nil
        await withCheckedContinuation { continuation in
            IosDataBridge.shared.loadSubstitutions(
                forceRefresh: force,
                onResult: { result in
                    self.entries = result
                    self.isLoading = false
                    continuation.resume()
                },
                onError: { message in
                    self.errorMessage = message
                    self.isLoading = false
                    continuation.resume()
                }
            )
        }
    }
}

private struct IdentifiableSubstitution: Identifiable {
    let entry: SubstitutionEntry
    var id: String { entry.id }
}

private struct SubstitutionGlassCard: View {
    let entry: SubstitutionEntry

    private var badgeColor: Color {
        switch entry.type.lowercased() {
        case "entfall": return .red
        case "verlegung": return .orange
        default: return MerianTheme.accentLight
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text(entry.period)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(badgeColor, in: Capsule())

                Text(entry.type)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(badgeColor)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 4)
                    .liquidGlassCapsule(tint: badgeColor)

                Spacer()

                if entry.isNew {
                    Circle()
                        .fill(Color.green)
                        .frame(width: 8, height: 8)
                }

                Text(entry.className)
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.secondary)
            }

            Text(entry.subject)
                .font(.headline)
                .foregroundStyle(.primary)

            if !entry.details.isEmpty {
                Text(entry.details)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }

            if !entry.roomInfo.isEmpty {
                Text(entry.roomInfo)
                    .font(.caption)
                    .foregroundStyle(.tertiary)
                    .lineLimit(1)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .liquidGlassCard(cornerRadius: 20)
    }
}

private struct SubstitutionDetailSheet: View {
    let entry: SubstitutionEntry
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section("Details") {
                    LabeledContent("Fach", value: entry.subject)
                    LabeledContent("Stunde", value: entry.period)
                    LabeledContent("Art", value: entry.type)
                    LabeledContent("Klasse", value: entry.className)
                    if !entry.dayLabel.isEmpty {
                        LabeledContent("Tag", value: entry.dayLabel)
                    }
                }
                if !entry.details.isEmpty || !entry.roomInfo.isEmpty {
                    Section("Hinweise") {
                        if !entry.details.isEmpty {
                            Text(entry.details)
                        }
                        if !entry.roomInfo.isEmpty {
                            Text(entry.roomInfo)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle(entry.subject)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
