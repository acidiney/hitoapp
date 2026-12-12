import HitoKit
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Group {
            switch model.step {
            case .opening:
                Theme.ground.ignoresSafeArea()
            case let .connecting(address):
                ConnectingView(address: address)
            case .choose:
                onboarding(ChooseLibraryView())
            case .address:
                onboarding(ServerAddressView())
            case let .unencrypted(found):
                onboarding(NotEncryptedView(found: found))
            case let .createAdministrator(address):
                onboarding(SetupView(address: address))
            case let .signIn(address, reason):
                onboarding(SignInView(address: address, reason: reason))
            case let .unreachable(address):
                onboarding(UnreachableView(address: address))
            case let .locked(address, user):
                LockView(address: address, user: user)
            case let .signedIn(address, user):
                MainView(address: address, user: user)
            }
        }
        .tint(Theme.focus)
    }

    private func onboarding<Content: View>(_ content: Content) -> some View {
        content
            .id(publicStep)
            .transition(.opacity)
            .animation(reduceMotion ? nil : .easeInOut(duration: 0.2), value: publicStep)
    }

    private var publicStep: AppModel.Step? {
        switch model.step {
        case .choose, .address, .unencrypted, .createAdministrator, .signIn, .unreachable: model.step
        default: nil
        }
    }
}
