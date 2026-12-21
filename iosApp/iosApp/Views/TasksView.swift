import SwiftUI
import Shared

struct TasksView: View {
    @State private var tasks: [TaskItem] = []
    @State private var showAddSheet = false
    @State private var newTitle = ""
    @State private var newSubject = ""
    @State private var newDescription = ""

    var body: some View {
        NavigationStack {
            ZStack {
                MerianGlassBackground()

                ScrollView {
                    LazyVStack(spacing: 10) {
                        if tasks.isEmpty {
                            ContentUnavailableView(
                                "Keine Aufgaben",
                                systemImage: "checklist",
                                description: Text("Tippe oben rechts auf +, um eine neue Aufgabe hinzuzufügen.")
                            )
                            .padding(.top, 40)
                        } else {
                            ForEach(tasks, id: \.id) { task in
                                TaskGlassRow(
                                    task: task,
                                    onToggleComplete: {
                                        IosDataBridge.shared.toggleTaskCompleted(taskId: task.id)
                                        tasks = IosDataBridge.shared.getTasks()
                                    },
                                    onToggleStar: {
                                        IosDataBridge.shared.toggleTaskStarred(taskId: task.id)
                                        tasks = IosDataBridge.shared.getTasks()
                                    }
                                )
                                .contextMenu {
                                    Button(role: .destructive) {
                                        IosDataBridge.shared.deleteTask(taskId: task.id)
                                        tasks = IosDataBridge.shared.getTasks()
                                    } label: {
                                        Label("Löschen", systemImage: "trash")
                                    }
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 24)
                }
                .refreshable {
                    await sync()
                }
            }
            .navigationTitle("Aufgaben")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showAddSheet = true
                    } label: {
                        Image(systemName: "plus")
                    }
                    .accessibilityLabel("Neue Aufgabe")
                }
            }
            .sheet(isPresented: $showAddSheet) {
                NavigationStack {
                    Form {
                        TextField("Titel", text: $newTitle)
                        TextField("Fach (optional)", text: $newSubject)
                        TextField("Notiz (optional)", text: $newDescription, axis: .vertical)
                            .lineLimit(3...6)
                    }
                    .navigationTitle("Neue Aufgabe")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("Abbrechen") {
                                showAddSheet = false
                            }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Speichern") {
                                IosDataBridge.shared.addTask(
                                    title: newTitle,
                                    subject: newSubject,
                                    description: newDescription
                                )
                                newTitle = ""
                                newSubject = ""
                                newDescription = ""
                                tasks = IosDataBridge.shared.getTasks()
                                showAddSheet = false
                            }
                            .disabled(newTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
                }
                .presentationDetents([.medium])
            }
            .task {
                tasks = IosDataBridge.shared.getTasks()
                await sync()
            }
        }
    }

    private func sync() async {
        await withCheckedContinuation { continuation in
            IosDataBridge.shared.syncTasks { updated in
                self.tasks = updated
                continuation.resume()
            }
        }
    }
}

private struct TaskGlassRow: View {
    let task: TaskItem
    let onToggleComplete: () -> Void
    let onToggleStar: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onToggleComplete) {
                Image(systemName: task.isCompleted ? "checkmark.circle.fill" : "circle")
                    .font(.title3)
                    .foregroundStyle(task.isCompleted ? MerianTheme.accent : .secondary)
            }
            .buttonStyle(.plain)

            VStack(alignment: .leading, spacing: 3) {
                Text(task.title)
                    .font(.body.weight(.medium))
                    .strikethrough(task.isCompleted)
                    .foregroundStyle(task.isCompleted ? .secondary : .primary)

                HStack(spacing: 8) {
                    if !task.subject.isEmpty {
                        Text(task.subject)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(MerianTheme.accent)
                    }
                    if !task.dueDate.isEmpty {
                        Text(task.dueDate)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }

            Spacer()

            Button(action: onToggleStar) {
                Image(systemName: task.isStarred ? "star.fill" : "star")
                    .foregroundStyle(task.isStarred ? .yellow : .secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .liquidGlassCard(cornerRadius: 18)
    }
}
