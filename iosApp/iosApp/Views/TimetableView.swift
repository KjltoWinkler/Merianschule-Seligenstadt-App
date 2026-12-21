import SwiftUI
import Shared

struct TimetableView: View {
    @State private var days: [TimetableDay] = []
    @State private var selectedDay: TimetableDay?
    @State private var lessons: [TimetableLesson] = []
    @State private var selectedTeacher: TeacherInfo?
    @State private var userClass = "09AR"

    var body: some View {
        NavigationStack {
            ZStack {
                MerianGlassBackground()

                VStack(spacing: 12) {
                    if !days.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(days, id: \.id) { day in
                                    let isSelected = selectedDay?.id == day.id
                                    Button {
                                        withAnimation(.spring(duration: 0.28)) {
                                            selectedDay = day
                                            lessons = IosDataBridge.shared.getLessonsForDay(day: day)
                                        }
                                    } label: {
                                        Text(day.shortName)
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(isSelected ? .white : .primary)
                                            .padding(.horizontal, 18)
                                            .padding(.vertical, 9)
                                            .background(
                                                isSelected ? AnyShapeStyle(MerianTheme.accent) : AnyShapeStyle(Color.clear),
                                                in: Capsule()
                                            )
                                            .liquidGlassCapsule()
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 16)
                        }
                    }

                    ScrollView {
                        LazyVStack(spacing: 10) {
                            if lessons.isEmpty {
                                ContentUnavailableView(
                                    "Kein Unterricht",
                                    systemImage: "calendar",
                                    description: Text("Für diesen Tag sind keine Stunden hinterlegt.")
                                )
                                .padding(.top, 40)
                            } else {
                                ForEach(lessons, id: \.id) { lesson in
                                    Button {
                                        if !lesson.teacherCode.isEmpty {
                                            selectedTeacher = IosDataBridge.shared.getTeacherInfo(code: lesson.teacherCode)
                                        }
                                    } label: {
                                        LessonGlassRow(lesson: lesson)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        .padding(.horizontal, 16)
                        .padding(.bottom, 24)
                    }
                    .refreshable {
                        await refresh()
                    }
                }
                .padding(.top, 8)
            }
            .navigationTitle("Stundenplan")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Text(userClass)
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .liquidGlassCapsule()
                }
            }
            .sheet(item: Binding(
                get: { selectedTeacher.map(IdentifiableTeacher.init) },
                set: { selectedTeacher = $0?.teacher }
            )) { wrapper in
                TeacherDetailSheet(teacher: wrapper.teacher)
            }
            .task {
                if days.isEmpty {
                    days = IosDataBridge.shared.getAllDays()
                    userClass = IosDataBridge.shared.getEffectiveUserClass()
                    let initial = IosDataBridge.shared.getInitialDay()
                    selectedDay = initial
                    lessons = IosDataBridge.shared.getLessonsForDay(day: initial)
                    await refresh()
                }
            }
        }
    }

    private func refresh() async {
        await withCheckedContinuation { continuation in
            IosDataBridge.shared.refreshTimetable(className: userClass) { _ in
                if let current = self.selectedDay {
                    self.lessons = IosDataBridge.shared.getLessonsForDay(day: current)
                }
                continuation.resume()
            }
        }
    }
}

private struct IdentifiableTeacher: Identifiable {
    let teacher: TeacherInfo
    var id: String { teacher.code }
}

private struct LessonGlassRow: View {
    let lesson: TimetableLesson

    var body: some View {
        HStack(spacing: 14) {
            VStack(spacing: 2) {
                Text("\(lesson.periodNumber)")
                    .font(.title3.weight(.bold).monospacedDigit())
                    .foregroundStyle(MerianTheme.accent)
                Text(lesson.timeRange)
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .frame(width: 68)

            Divider()
                .frame(height: 36)

            VStack(alignment: .leading, spacing: 3) {
                Text(lesson.subject)
                    .font(.headline)
                    .foregroundStyle(.primary)
                HStack(spacing: 10) {
                    if !lesson.room.isEmpty {
                        Label(lesson.room, systemImage: "mappin.and.ellipse")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    if !lesson.teacherCode.isEmpty {
                        Label(lesson.teacherCode, systemImage: "person")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }

            Spacer()

            if !lesson.teacherCode.isEmpty {
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.tertiary)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .liquidGlassCard(cornerRadius: 18)
    }
}

private struct TeacherDetailSheet: View {
    let teacher: TeacherInfo
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section("Lehrkraft") {
                    LabeledContent("Name", value: teacher.fullName)
                    LabeledContent("Kürzel", value: teacher.code)
                    if !teacher.email.isEmpty {
                        LabeledContent("E-Mail", value: teacher.email)
                    }
                    if !teacher.officeHours.isEmpty {
                        LabeledContent("Sprechzeit", value: teacher.officeHours)
                    }
                }
                if !teacher.subjects.isEmpty {
                    Section("Fächer") {
                        Text(teacher.subjects.joined(separator: ", "))
                    }
                }
            }
            .navigationTitle(teacher.fullName)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium])
    }
}
