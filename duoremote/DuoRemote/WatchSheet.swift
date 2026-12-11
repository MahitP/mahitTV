import SwiftUI

/// The Watch tab (couch-tv #8): Keep Watching (tap to pick it up on the TV), the TV's apps, and Move, which pauses what
/// plays and carries on on another mahitTV. All through mahitTV's ToolServer (TV.tool).
struct WatchSheet: View {
    let tv: TV
    @Environment(\.dismiss) private var dismiss
    @State private var list: WatchList?
    @State private var problem: String?
    @State private var taps = 0
    @State private var moved: String?

    var body: some View {
        NavigationStack {
            Group {
                if let list {
                    content(list)
                } else if let problem {
                    ContentUnavailableView("Can't load", systemImage: "wifi.exclamationmark", description: Text(problem))
                } else {
                    ProgressView()
                }
            }
            .navigationTitle("Watch")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: taps)
        .task { await load() }
        .refreshable { await load() }
        .preferredColorScheme(.dark)
    }

    private func content(_ list: WatchList) -> some View {
        List {
            if !list.keep_watching.isEmpty {
                Section("Keep Watching") {
                    ForEach(list.keep_watching) { show in
                        Button { run { try await tv.resume(show) } } label: { ShowRow(show: show) }
                    }
                }
            }
            if !list.apps.isEmpty {
                Section("Apps") {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 120), spacing: 10)], spacing: 10) {
                        ForEach(list.apps) { app in
                            Button { run { try await tv.open(app) } } label: {
                                Text(app.name)
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                    .frame(maxWidth: .infinity, minHeight: 52)
                            }
                            .buttonStyle(.glass)
                            .tint(.white)
                        }
                    }
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets(top: 6, leading: 0, bottom: 6, trailing: 0))
                }
            }
            if !list.tvs.isEmpty {
                Section {
                    ForEach(list.tvs, id: \.self) { other in
                        Button {
                            run {
                                try await tv.move(to: other)
                                moved = other
                            }
                        } label: {
                            Label("Move to \(other)", systemImage: "arrow.right.to.line.compact")
                        }
                    }
                } header: {
                    Text("Move What's Playing")
                } footer: {
                    if let moved { Text("Carrying on in \(moved).") } else { Text("Pauses here and carries on there, at the same point.") }
                }
            }
            if list.keep_watching.isEmpty && list.apps.isEmpty && list.tvs.isEmpty {
                Text("Nothing here yet.").foregroundStyle(.secondary)
            }
        }
    }

    private func load() async {
        do {
            list = try await tv.watchList()
            problem = nil
        } catch {
            problem = error.localizedDescription
        }
    }

    /// One action on the TV: a tap's haptic, then the TV's own words if it fails.
    private func run(_ action: @escaping () async throws -> Void) {
        taps += 1
        Task {
            do {
                try await action()
            } catch {
                problem = error.localizedDescription
                list = nil
            }
        }
    }
}

private struct ShowRow: View {
    let show: WatchList.Show

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(show.title).font(.headline).foregroundStyle(.white).lineLimit(1)
            HStack(spacing: 8) {
                Text(show.app).font(.subheadline).foregroundStyle(.secondary)
                if let percent = show.percent {
                    ProgressView(value: Double(percent), total: 100)
                        .tint(.white)
                        .frame(width: 80)
                }
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
        .accessibilityHint("Picks it up on the TV")
    }
}
