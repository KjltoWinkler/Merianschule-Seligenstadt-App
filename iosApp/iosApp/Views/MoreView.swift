import SwiftUI
import Shared

struct MoreView: View {
    @State private var showLegacyCompose = false

    var body: some View {
        NavigationStack {
            ZStack {
                MerianGlassBackground()

                List {
                    Section("Merianschule iOS") {
                        LabeledContent("UI-Engine", value: "SwiftUI + Liquid Glass")
                        LabeledContent("Shared-Logik", value: "Kotlin Multiplatform")
                    }

                    Section("Weitere Funktionen") {
                        Button {
                            showLegacyCompose = true
                        } label: {
                            Label("Vollständige KMP-Ansicht öffnen", systemImage: "square.stack.3d.up")
                        }
                    }
                }
                .scrollContentBackground(.hidden)
            }
            .navigationTitle("Mehr")
            .fullScreenCover(isPresented: $showLegacyCompose) {
                NavigationStack {
                    ComposeFallbackView()
                        .ignoresSafeArea()
                        .toolbar {
                            ToolbarItem(placement: .topBarTrailing) {
                                Button("Schließen") {
                                    showLegacyCompose = false
                                }
                            }
                        }
                }
            }
        }
    }
}

struct ComposeFallbackView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
