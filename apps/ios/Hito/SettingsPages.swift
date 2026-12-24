import HitoKit
import PhotosUI
import SwiftUI

struct SettingsGroup<Rows: View>: View {
    let title: String
    @ViewBuilder let rows: Rows

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(Theme.section).frame(minHeight: 44).accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) { rows }
        }
    }
}

struct ProfileView: View {
    @Environment(AppModel.self) private var model
    @State private var name = ""
    @State private var devices: [Device]?
    @State private var devicesNote: String?
    @State private var problem: String?
    @State private var saved = false
    @State private var confirmingSignOut = false
    @State private var changingPassword = false
    @State private var passwordNote: String?
    @State private var photo: PhotosPickerItem?
    @State private var photoBusy = false
    @State private var deletingAccount = false

    var user: User? {
        if case let .signedIn(_, user) = model.step { return user }
        return nil
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                if let user {
                    SettingsGroup(title: "Photo") {
                        HStack(spacing: 16) {
                            AccountPicture(user: user, size: 72, fill: Theme.tile, font: Theme.pageTitle)
                                .overlay { if photoBusy { ProgressView().tint(Theme.text) } }
                            VStack(alignment: .leading, spacing: 8) {
                                PhotosPicker(selection: $photo, matching: .images) {
                                    Text(user.avatarVersion == nil ? "Choose photo" : "Change photo")
                                        .font(Theme.smallMedium)
                                        .foregroundStyle(Theme.text)
                                        .padding(.horizontal, 16)
                                        .frame(minHeight: 44)
                                        .overlay(Capsule().strokeBorder(Theme.line))
                                }
                                .disabled(photoBusy)
                                if user.avatarVersion != nil {
                                    Button { Task { await removePhoto() } } label: {
                                        Text("Remove photo").font(Theme.smallMedium).foregroundStyle(Theme.focus).frame(minHeight: 44)
                                    }
                                    .buttonStyle(.wholeLabel)
                                    .disabled(photoBusy)
                                }
                            }
                            Spacer(minLength: 0)
                        }
                    }
                }
                SettingsGroup(title: "Name") {
                    VStack(alignment: .leading, spacing: 8) {
                        TextField("", text: $name, prompt: Text(user?.username ?? "").foregroundStyle(Theme.quiet))
                            .accessibilityLabel("Display name")
                            .padding(.horizontal, 16)
                            .frame(minHeight: 48)
                            .background(Capsule().fill(Theme.field))
                            .overlay(Capsule().strokeBorder(Theme.line))
                            .onChange(of: name) { saved = false }
                        HStack(spacing: 12) {
                            OutlineButton(title: "Save name") { Task { await rename() } }
                                .disabled(name.trimmingCharacters(in: .whitespaces) == (user?.displayName ?? ""))
                            if saved { Text("Saved.").font(Theme.small).foregroundStyle(Theme.soft) }
                        }
                        Text("Leave it blank to show your username, \(user?.username ?? "").").font(Theme.small).foregroundStyle(Theme.quiet)
                    }
                }
                SettingsGroup(title: "Password") {
                    SettingRow(title: "Change your password", detail: passwordNote ?? "Other devices sign out when it changes.") {
                        OutlineButton(title: "Change") { changingPassword = true }
                    }
                }
                SettingsGroup(title: "Devices") {
                    if let devices {
                        ForEach(Array(devices.enumerated()), id: \.element.id) { index, device in
                            SettingRow(title: device.name, detail: device.current ? "This device" : "Last used \(device.lastSeen.formatted(.relative(presentation: .named)))", divided: index < devices.count - 1) {
                                if !device.current {
                                    Button { Task { await signOut(device) } } label: {
                                        Text("Sign out").font(Theme.smallMedium).foregroundStyle(Theme.focus).padding(.horizontal, 12).frame(minHeight: 44)
                                    }
                                    .buttonStyle(.wholeLabel)
                                    .padding(.trailing, -12)
                                    .accessibilityLabel("Sign out \(device.name)")
                                }
                            }
                        }
                    } else {
                        ProgressView().tint(Theme.soft).frame(maxWidth: .infinity, minHeight: 60)
                    }
                    if devices?.contains(where: { !$0.current }) == true {
                        Button { Task { await signOutOthers() } } label: {
                            Text("Sign out everywhere else").font(Theme.smallStrong).foregroundStyle(Theme.focus).frame(minHeight: 44)
                        }
                        .buttonStyle(.wholeLabel)
                    }
                }
                if user != nil {
                    SettingsGroup(title: "Delete account") {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Delete your account and its private data from this server. This cannot be undone.")
                                .font(Theme.small).foregroundStyle(Theme.quiet)
                            Button { deletingAccount = true } label: {
                                Text("Delete my account").font(Theme.bodyMedium).foregroundStyle(Theme.danger).frame(minHeight: 44)
                            }
                            .buttonStyle(.wholeLabel)
                            .accessibilityIdentifier("open-account-deletion")
                        }
                    }
                }
                if let devicesNote { Text(devicesNote).font(Theme.small).foregroundStyle(Theme.soft) }
                if let problem { Text(problem).font(Theme.small).foregroundStyle(Theme.alert) }
                Button { confirmingSignOut = true } label: {
                    Text("Sign out of this device").font(Theme.bodyMedium).foregroundStyle(Color(hex: 0xf0a08c)).frame(minHeight: 44)
                }
                .buttonStyle(.wholeLabel)
                .confirmationDialog("Sign out of this device?", isPresented: $confirmingSignOut, titleVisibility: .visible) {
                    Button("Sign out", role: .destructive) { model.signOut() }
                } message: {
                    Text("The music stops. Sign in again to keep listening here.")
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
        .scrollIndicators(.hidden)
        .sheet(isPresented: $changingPassword) {
            PasswordSheet { current, new in
                guard let api = model.api else { return "Sign in again to change your password." }
                do {
                    passwordNote = try await Profile(api: api).changePassword(current: current, new: new)
                    await loadDevices()
                    return nil
                } catch PasswordChange.Problem.wrongPassword {
                    return "The current password isn't right."
                } catch PasswordChange.Problem.tooManyTries {
                    return "Too many tries. Wait a few minutes, then try again."
                } catch {
                    model.handle(error)
                    return "Your password didn't change. Try again."
                }
            }
        }
        .sheet(isPresented: $deletingAccount) {
            if let user {
                DeleteMyAccountSheet(user: user) { username, password, confirmsAdminLoss in
                    guard let api = model.api else { return "Sign in again before deleting your account." }
                    guard let context = model.accountDeletionContext() else { return "Sign in again before deleting your account." }
                    guard context.address == api.address, context.userID == user.id else { return "Sign in again before deleting your account." }
                    do {
                        try await Profile(api: api).deleteAccount(username: username, currentPassword: password, confirmAdministratorLoss: confirmsAdminLoss)
                        model.deleteCompleted(context)
                        return nil
                    } catch Profile.DeleteAccountProblem.conflict {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        return "The account changed. Check the username and current password, then try again."
                    } catch Profile.DeleteAccountProblem.wrongPassword {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        return "The current password isn't right."
                    } catch Profile.DeleteAccountProblem.tooManyTries {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        return "Too many tries. Wait a few minutes, then try again."
                    } catch Profile.DeleteAccountProblem.locked {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        model.handle(HitoAPI.Problem.locked)
                        return "This account is locked. Unlock it, then try again."
                    } catch Profile.DeleteAccountProblem.unsupported {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        return "This server version doesn't support deleting your account here. Ask the server operator for help."
                    } catch Profile.DeleteAccountProblem.administratorConfirmationRejected {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        return "The server rejected administrator deletion. Check your password, or ask the machine owner to update the server."
                    } catch HitoAPI.Problem.noAnswer {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        model.handle(HitoAPI.Problem.noAnswer)
                        return "Couldn't confirm deletion. Sign in again to check."
                    } catch {
                        guard model.isCurrent(context) else { return "Your session changed. Sign in again." }
                        model.handle(error)
                        return "Couldn't confirm deletion. Sign in again to check."
                    }
                }
            }
        }
        .task {
            name = user?.displayName ?? ""
            await loadDevices()
        }
        .onChange(of: photo) {
            guard let photo else { return }
            Task { await upload(photo) }
        }
    }

    private func upload(_ item: PhotosPickerItem) async {
        guard let api = model.api else { return }
        photoBusy = true
        problem = nil
        defer { photoBusy = false; photo = nil }
        guard let data = try? await item.loadTransferable(type: Data.self), let picture = UIImage(data: data), let jpeg = picture.squareJPEG(side: 1024) else {
            problem = "That photo couldn't be opened. Choose another one."
            return
        }
        do {
            model.renamed(try await Profile(api: api).setPhoto(jpeg))
        } catch let photoProblem as Profile.PhotoProblem {
            problem = photoProblem.message
        } catch {
            problem = "Your photo didn't save. Try again."
            model.handle(error)
        }
    }

    private func removePhoto() async {
        guard let api = model.api else { return }
        photoBusy = true
        problem = nil
        defer { photoBusy = false }
        do {
            model.renamed(try await Profile(api: api).removePhoto())
        } catch {
            problem = "Your photo is still there. Try again."
            model.handle(error)
        }
    }

    private func rename() async {
        guard let api = model.api else { return }
        problem = nil
        do {
            let user = try await Profile(api: api).rename(name)
            model.renamed(user)
            name = user.displayName ?? ""
            saved = true
        } catch {
            problem = "Your name didn't save. Try again."
            model.handle(error)
        }
    }

    private func signOutOthers() async {
        guard let api = model.api else { return }
        do {
            let count = try await Profile(api: api).signOutOthers()
            devicesNote = count == 1 ? "Signed out 1 other device." : "Signed out \(count) other devices."
            await loadDevices()
        } catch {
            problem = "Your other devices are still signed in. Try again."
            model.handle(error)
        }
    }

    private func signOut(_ device: Device) async {
        guard let api = model.api else { return }
        problem = nil
        do {
            try await Profile(api: api).signOut(device: device.id)
            devices?.removeAll { $0.id == device.id }
        } catch {
            problem = "\(device.name) is still signed in. Try again."
            model.handle(error)
        }
    }

    private func loadDevices() async {
        guard let api = model.api else { return }
        do {
            devices = try await Profile(api: api).devices()
        } catch {
            problem = "Your devices didn't load."
            devices = []
            model.handle(error)
        }
    }
}

struct DeleteMyAccountSheet: View {
    @Environment(\.dismiss) private var dismiss
    let user: User
    let delete: (String, String, Bool) async -> String?
    @FocusState private var focusedField: DeleteAccountField?
    @State private var typedUsername = ""
    @State private var password = ""
    @State private var confirmsAdministratorLoss = false
    @State private var problem: String?
    @State private var working = false

    private var canDelete: Bool {
        !working && !password.isEmpty && typedUsername == user.username && (!user.admin || confirmsAdministratorLoss)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Delete your account?").font(Theme.playing).accessibilityAddTraits(.isHeader)
                Text("Your account, personal library in Hito, playlists, likes, listening history, connections and credentials are deleted from this server. Music files in your folders are left untouched. The server operator's backups may keep data until they expire. This cannot be undone.")
                    .font(Theme.small).foregroundStyle(Theme.soft)
                if user.admin {
                    Text("If you’re the last administrator, nobody can manage this server until its owner runs the recovery command. Setup stays closed. Other accounts and shared music remain.")
                        .font(Theme.small).foregroundStyle(Theme.quiet)
                    Toggle("I understand I may leave the server without an administrator.", isOn: $confirmsAdministratorLoss)
                        .font(Theme.small)
                        .tint(Theme.focus)
                        .accessibilityLabel("I understand I may leave the server without an administrator")
                        .accessibilityIdentifier("confirm-admin-loss")
                        .disabled(working)
                }
                Text("Enter your password and type \(user.username) to confirm.").font(Theme.small).foregroundStyle(Theme.quiet)
                SecureField("Current password", text: $password)
                    .textContentType(nil)
                    .accessibilityLabel("Current password")
                    .focused($focusedField, equals: .password)
                    .submitLabel(.next)
                    .onSubmit { focusedField = .username }
                    .padding(.horizontal, 16).frame(minHeight: 48).background(Capsule().fill(Theme.ground))
                    .disabled(working)
                TextField("Username", text: $typedUsername)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .textContentType(nil)
                    .accessibilityLabel("Type \(user.username) to confirm")
                    .focused($focusedField, equals: .username)
                    .submitLabel(.done)
                    .onSubmit { focusedField = nil }
                    .padding(.horizontal, 16).frame(minHeight: 48).background(Capsule().fill(Theme.ground))
                    .disabled(working)
                if let problem { Text(problem).font(Theme.small).foregroundStyle(Theme.alert) }
                Button {
                    guard canDelete else { return }
                    working = true
                    let confirmation = typedUsername
                    let currentPassword = password
                    let confirmsAdminLoss = user.admin && confirmsAdministratorLoss
                    Task {
                        let result = await delete(confirmation, currentPassword, confirmsAdminLoss)
                        if result == nil {
                            password = ""
                            typedUsername = ""
                        }
                        problem = result
                        working = false
                        if problem == nil { dismiss() }
                    }
                } label: {
                    Text(working ? "Deleting…" : "Delete my account")
                        .font(Theme.bodyStrong).foregroundStyle(Theme.danger)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .overlay(Capsule().strokeBorder(Color(hex: 0x5a3a32)))
                }
                .buttonStyle(.wholeLabel)
                .disabled(!canDelete)
                .accessibilityIdentifier("confirm-account-deletion")
                Button("Cancel", role: .cancel) {
                    typedUsername = ""
                    password = ""
                    dismiss()
                }
                .font(Theme.bodyMedium)
                .foregroundStyle(Theme.soft)
                .frame(maxWidth: .infinity, minHeight: 44)
                .disabled(working)
                Spacer(minLength: 0)
            }
            .padding(20).foregroundStyle(Theme.text)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Theme.field.ignoresSafeArea().onTapGesture { focusedField = nil })
        .presentationDetents([.large])
        .presentationBackground(Theme.field)
        .interactiveDismissDisabled(working)
        .disabled(working)
    }
}

private enum DeleteAccountField: Hashable {
    case password
    case username
}

struct PlaybackSettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var automaticLyrics: Bool?
    @State private var streaming: StreamingQuality?
    @State private var order: SourceOrder.Order?
    @State private var keep: KeepPlayedTracks?
    @State private var names: [String: String] = [:]
    @State private var problem: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                if let order {
                    SettingsGroup(title: "Source order") {
                        Text("Hito plays the first source in this list that has the track.")
                            .font(Theme.small)
                            .foregroundStyle(Theme.quiet)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.bottom, 4)
                        ForEach(Array(order.entries.enumerated()), id: \.element) { index, entry in
                            SettingRow(title: "\(index + 1). \(label(entry).title)", detail: label(entry).detail, divided: index < order.entries.count - 1) {
                                Menu {
                                    Button("Move up") { Task { await move(index, by: -1) } }.disabled(index == 0)
                                    Button("Move down") { Task { await move(index, by: 1) } }.disabled(index == order.entries.count - 1)
                                } label: {
                                    Icon("more-vertical").foregroundStyle(Theme.quiet).frame(width: 44, height: 44).contentShape(Circle())
                                }
                                .accessibilityLabel("Move \(label(entry).title)")
                            }
                        }
                    }
                    SettingsGroup(title: "When a source fails") {
                        SettingRow(title: "Try the next source", detail: "Up to six sources are tried for one play.") {
                            Switch(on: order.fallback, label: "Try the next source if one fails") { on in
                                var next = order
                                next.fallback = on
                                await save(next)
                            }
                        }
                    }
                } else if problem == nil {
                    ProgressView().tint(Theme.soft).frame(maxWidth: .infinity, minHeight: 60)
                }
                if let player = model.player {
                    let quality = streaming ?? StreamingQuality.preferred(account: player.account)
                    SettingsGroup(title: "Streaming") {
                        SettingRow(title: "Streaming quality", detail: "Applies when the next track opens. Remote sources keep their own quality.") {
                            Menu {
                                ForEach(StreamingQuality.allCases, id: \.self) { choice in
                                    Button {
                                        StreamingQuality.setPreferred(choice, account: player.account)
                                        streaming = choice
                                    } label: {
                                        if choice == quality {
                                            Label(choice.choice, systemImage: "checkmark")
                                        } else {
                                            Text(choice.choice)
                                        }
                                    }
                                }
                            } label: {
                                HStack(spacing: 4) {
                                    Text(quality.title)
                                    Icon("chevron-down", size: 14)
                                }
                                .font(Theme.small)
                                .foregroundStyle(Theme.text)
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                            }
                            .accessibilityLabel("Streaming quality, \(quality.choice)")
                        }
                    }
                    if let keep {
                        SettingsGroup(title: "Played tracks") {
                            SettingRow(title: "Keep played tracks", detail: "Hito saves a private copy of tracks from services after you play them, and of the next two in your queue, so they start without waiting. Turning this off removes these copies. Your Downloads stay.", divided: keep.on) {
                                Switch(on: keep.on, label: "Keep played tracks") { on in await keepPlayed(on) }
                            }
                            if keep.on {
                                SettingRow(title: "Space used", detail: keep.space) { EmptyView() }
                            }
                        }
                    }
                    SettingsGroup(title: "Lyrics") {
                        SettingRow(title: "Load lyrics automatically", detail: "Opening Lyrics asks your first lyrics provider for the playing track.") {
                            Switch(on: automaticLyrics ?? LyricChoices.automaticEnabled(account: player.account), label: "Load lyrics automatically") { on in
                                LyricChoices.setAutomatic(on, account: player.account)
                                automaticLyrics = on
                            }
                        }
                    }
                }
                if let problem { Text(problem).font(Theme.small).foregroundStyle(Theme.alert) }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
        .scrollIndicators(.hidden)
        .task { await load() }
    }

    private func label(_ entry: SourceOrder.Entry) -> (title: String, detail: String) {
        switch entry {
        case .localFiles: ("Local files", "Audio in your music folders")
        case .savedCopies: ("Saved copies", "Copies Hito saved for you")
        case .provider(let id): (names[id] ?? "Unavailable plugin", "Plugin")
        }
    }

    private func move(_ index: Int, by offset: Int) async {
        guard var next = order else { return }
        next.move(index, by: offset)
        await save(next)
    }

    private func save(_ next: SourceOrder.Order) async {
        guard let api = model.api else { return }
        problem = nil
        do {
            order = try await SourceOrder(api: api).save(next)
        } catch HitoAPI.Problem.refused {
            problem = "The order changed somewhere else. Here is the latest."
            await load()
        } catch {
            problem = "The order didn't save. Try again."
            model.handle(error)
        }
    }

    private func keepPlayed(_ on: Bool) async {
        guard let api = model.api else { return }
        problem = nil
        do {
            keep = try await AutomaticCopies(api: api).set(on)
        } catch {
            problem = on ? "Keep played tracks didn't turn on. Try again." : "Keep played tracks didn't turn off. Try again."
            model.handle(error)
        }
    }

    private func load() async {
        guard let api = model.api else { return }
        do {
            async let current = SourceOrder(api: api).load()
            async let plugins = Plugins(api: api).load()
            async let copies = AutomaticCopies(api: api).load()
            let (loaded, state, kept) = try await (current, plugins, copies)
            names = Dictionary(uniqueKeysWithValues: state.connections.map { ($0.id, $0.name) })
            order = loaded
            keep = kept
        } catch {
            problem = "Playback settings didn't load."
            model.handle(error)
        }
    }
}

struct AboutView: View {
    @Environment(AppModel.self) private var model
    @State private var confirmingChange = false

    var version: String {
        let info = Bundle.main.infoDictionary
        let short = info?["CFBundleShortVersionString"] as? String ?? "?"
        let build = info?["CFBundleVersion"] as? String ?? "?"
        return "\(short) (\(build))"
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                SettingsGroup(title: "This app") {
                    SettingRow(title: "Version", detail: version, divided: false) { EmptyView() }
                    if let supportURL = URL(string: "https://github.com/acidiney/hitoapp/blob/0b9bcff61e1d586bf192a40c9ec65623754bf93a/docs/guide/ios-support.md") {
                        SwiftUI.Link(destination: supportURL) {
                            HStack(spacing: 12) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("Hito support").font(Theme.bodyMedium).foregroundStyle(Theme.text)
                                    Text("Connection, account, playback and privacy help. Report non-sensitive issues.")
                                        .font(Theme.small).foregroundStyle(Theme.quiet)
                                }
                                Spacer(minLength: 8)
                                Icon("chevron-right", size: 16).foregroundStyle(Theme.quiet)
                            }
                            .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.wholeLabel)
                        .accessibilityLabel("Hito support")
                        .accessibilityHint("Open connection, account, playback and privacy help")
                    }
                }
                if case let .signedIn(address, _) = model.step {
                    SettingsGroup(title: "Server") {
                        SettingRow(title: "This app uses", detail: address.origin.absoluteString) {
                            OutlineButton(title: "Change") { confirmingChange = true }
                                .confirmationDialog("Use a different place?", isPresented: $confirmingChange, titleVisibility: .visible) {
                                    Button("Change") { model.changeServer() }
                                } message: {
                                    Text("The music stops and the first screen opens. You stay signed in to this server.")
                                }
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
        .scrollIndicators(.hidden)
    }
}

struct PasswordSheet: View {
    @Environment(\.dismiss) private var dismiss
    let save: (String, String) async -> String?
    @State private var current = ""
    @State private var new = ""
    @State private var again = ""
    @State private var problem: String?
    @State private var saving = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Change your password").font(Theme.playing).accessibilityAddTraits(.isHeader)
            Text("At least 12 characters. A long phrase is easier to remember. Other devices sign out when it changes.")
                .font(Theme.small)
                .foregroundStyle(Theme.soft)
            field("Current password", $current, .password)
            field("New password", $new, .newPassword)
            field("New password again", $again, .newPassword)
            if let problem {
                Text(problem).font(Theme.small).foregroundStyle(Theme.alert)
            }
            Button {
                if let invalid = PasswordChange.problem(new: new, again: again) {
                    problem = invalid
                    return
                }
                Task {
                    saving = true
                    problem = await save(current, new)
                    saving = false
                    if problem == nil { dismiss() }
                }
            } label: {
                Text(saving ? "Changing…" : "Change password")
                    .font(Theme.bodyStrong)
                    .foregroundStyle(Theme.onAccent)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(Capsule().fill(Theme.accent))
            }
            .buttonStyle(.wholeLabel)
            .disabled(saving || current.isEmpty || new.isEmpty || again.isEmpty)
            Spacer(minLength: 0)
        }
        .padding(20)
        .foregroundStyle(Theme.text)
        .presentationDetents([.large])
        .presentationBackground(Theme.field)
    }

    private func field(_ label: String, _ text: Binding<String>, _ content: UITextContentType) -> some View {
        SecureField("", text: text, prompt: Text(label).foregroundStyle(Theme.quiet))
            .textContentType(content)
            .accessibilityLabel(label)
            .padding(.horizontal, 16)
            .frame(minHeight: 48)
            .background(Capsule().fill(Theme.ground))
    }
}

extension UIImage {
    func squareJPEG(side: CGFloat) -> Data? {
        let edge = min(size.width, size.height)
        guard edge > 0 else { return nil }
        let target = min(side, edge)
        let scale = target / edge
        let drawn = CGSize(width: size.width * scale, height: size.height * scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: CGSize(width: target, height: target), format: format).image { _ in
            draw(in: CGRect(x: (target - drawn.width) / 2, y: (target - drawn.height) / 2, width: drawn.width, height: drawn.height))
        }
        return image.jpegData(compressionQuality: 0.85)
    }
}
