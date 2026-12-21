import SwiftUI

struct ContentView: View {
    var body: some View {
        TabView {
            SubstitutionsView()
                .tabItem {
                    Label("Vertretungen", systemImage: "arrow.triangle.swap")
                }

            TimetableView()
                .tabItem {
                    Label("Stundenplan", systemImage: "calendar")
                }

            TasksView()
                .tabItem {
                    Label("Aufgaben", systemImage: "checklist")
                }

            NewsView()
                .tabItem {
                    Label("Aktuelles", systemImage: "newspaper")
                }

            MoreView()
                .tabItem {
                    Label("Mehr", systemImage: "ellipsis.circle")
                }
        }
        .tint(MerianTheme.accent)
        .liquidGlassTabBarBehavior()
    }
}
