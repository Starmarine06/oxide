import Shared
import SwiftUI
import UIKit

/// Offers and short messages, wherever the user is.
struct Banner: View {
    @EnvironmentObject var model: Model

    var body: some View {
        VStack(spacing: 8) {
            if let offer = model.together.offer {
                card(offer)
            }
            if let notice = model.together.notice {
                Text(notice)
                    .font(.subheadline)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .surface(22)
                    .task(id: notice) {
                        try? await Task.sleep(nanoseconds: 4_000_000_000)
                        if !Task.isCancelled { model.together.clearNotice() }
                    }
            }
        }
        .padding(.horizontal, 16)
    }

    private func card(_ offer: ContinueOffer) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading) {
                Text(offer.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                Text("Playing on \(offer.from)").font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer(minLength: 0)
            Button("Continue Here") { model.together.take() }.font(.subheadline.weight(.semibold))
            Button { model.together.dismiss() } label: { Image(systemName: "xmark") }
                .accessibilityLabel("Dismiss")
        }
        .padding(14)
        .surface(22)
    }
}

/// Takes a pasted invite or pairing link.
private struct LinkField: View {
    @EnvironmentObject var model: Model
    let prompt: String
    let action: String
    @State private var text = ""
    @State private var bad = false

    var body: some View {
        TextField(prompt, text: $text)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
        Button(action) {
            bad = !model.ask(text)
        }
        .disabled(text.trimmingCharacters(in: .whitespaces).isEmpty)
        if bad { Text("That is not an Oxide link or code.").font(.footnote).foregroundStyle(.red) }
    }
}

struct JamScreen: View {
    @EnvironmentObject var model: Model
    /// False inside a sheet, where Oxide's own bars are not underneath.
    var padded = true

    var body: some View {
        List {
            if model.together.jam.active {
                active
            } else {
                Section {
                    Button("Start a Jam") { model.together.host() }
                } footer: {
                    Text("Listen together, in time, with people on Oxide for iPhone, Android or desktop.")
                }
                Section("Join one") { LinkField(prompt: "Invite link or code", action: "Join") }
            }
        }
        .modifier(OptionalInset(on: padded))
        .navigationTitle("Oxide Jam")
        .navigationBarTitleDisplayMode(padded ? .large : .inline)
    }

    @ViewBuilder private var active: some View {
        let jam = model.together.jam
        Section {
            Text(jam.connecting ? "Connecting" : jam.host ? "You are hosting" : "You are listening along")
                .font(.headline)
            if !jam.members.isEmpty { Text(jam.members.joined(separator: ", ")).foregroundStyle(.secondary) }
            Button {
                present(UIActivityViewController(activityItems: [model.together.invite], applicationActivities: nil))
            } label: { Label("Invite", systemImage: "square.and.arrow.up") }
            if let song = model.playback.current {
                Button { model.together.add(song: song) } label: { Label("Add Current Song", systemImage: "plus") }
            }
            Button(jam.host ? "End Jam" : "Leave", role: .destructive) { model.together.leave() }
        }
        if jam.host { rules }
        Section("Jam queue") {
            if jam.queue.isEmpty { Text("Add songs from any song's menu.").foregroundStyle(.secondary) }
            ForEach(Array(jam.queue.enumerated()), id: \.offset) { index, track in
                queued(index, track, host: jam.host)
            }
        }
    }

    private var rules: some View {
        Section {
            Toggle("Everyone can control playback", isOn: Binding(
                get: { model.together.jam.everyoneControls },
                set: { model.together.setRules(everyoneControls: $0, guestsAdd: model.together.jam.guestsAdd) }
            ))
            Toggle("Guests can add songs", isOn: Binding(
                get: { model.together.jam.guestsAdd },
                set: { model.together.setRules(everyoneControls: model.together.jam.everyoneControls, guestsAdd: $0) }
            ))
        }
    }

    private func queued(_ index: Int, _ track: JamTrack, host: Bool) -> some View {
        HStack {
            VStack(alignment: .leading) {
                Text(track.title.isEmpty ? "Song" : track.title).lineLimit(1)
                Text(track.by).font(.footnote).foregroundStyle(.secondary)
            }
            Spacer()
            if host {
                Button { model.together.playQueued(index: Int32(index)) } label: { Image(systemName: "play.fill") }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Play now")
                Button { model.together.remove(index: Int32(index)) } label: { Image(systemName: "xmark") }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Remove")
            }
        }
    }
}

private struct OptionalInset: ViewModifier {
    let on: Bool

    func body(content: Content) -> some View {
        if on { content.barInset() } else { content }
    }
}

struct DevicesScreen: View {
    @EnvironmentObject var model: Model

    var body: some View {
        List {
            if model.together.paired {
                paired
            } else {
                Section {
                    Button("Sync Through My Account") { model.together.lookInAccount(asked: true) }
                } footer: {
                    Text("Pair through your YouTube account, or paste the pairing link shown by Oxide on your computer.")
                }
                Section("Pairing link") { LinkField(prompt: "Paste a pairing link", action: "Pair") }
            }
        }
        .barInset()
        .navigationTitle("Other Devices")
    }

    @ViewBuilder private var paired: some View {
        let devices = model.together.devices
        Section("Your devices") {
            if devices.isEmpty { Text("No other device seen yet.").foregroundStyle(.secondary) }
            ForEach(Array(devices.enumerated()), id: \.offset) { _, device in
                HStack {
                    Text(device.name)
                    Spacer()
                    Button("Play There") { model.together.sendTo(device: device) }.buttonStyle(.borderless)
                }
            }
        }
        Section {
            Button("Continue Here") { model.together.take() }
            Button("Unpair", role: .destructive) { model.together.unpair() }
        }
    }
}
