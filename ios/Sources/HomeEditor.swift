import SwiftUI

/// Add, remove and reorder the blocks on Home.
struct HomeEditor: View {
    @EnvironmentObject var look: Look

    private var others: [HomeSection] { HomeSection.allCases.filter { !look.sections.contains($0) } }

    var body: some View {
        List {
            Section {
                ForEach(look.sections) { Text($0.name) }
                    .onMove { look.sections.move(fromOffsets: $0, toOffset: $1) }
                    .onDelete { look.sections.remove(atOffsets: $0) }
            } header: {
                Text("On Home")
            } footer: {
                Text("Drag the handles to reorder. The red button takes a section off.")
            }
            if !others.isEmpty {
                Section("Add") {
                    ForEach(others) { section in
                        Button { withAnimation { look.sections.append(section) } } label: {
                            Label(section.name, systemImage: "plus.circle.fill")
                        }
                    }
                }
            }
            Section {
                Button("Put Back the Usual Home") { withAnimation { look.sections = HomeSection.usual } }
            }
        }
        // Always editing, so the handles are there without another tap.
        .environment(\.editMode, .constant(.active))
        .navigationTitle("Edit Home")
        .navigationBarTitleDisplayMode(.inline)
    }
}
