import HitoKit
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            if publicTransitionKey != nil {
                ZStack {
                    publicContent
                        .id(publicTransitionKey)
                        .transition(.opacity)
                }
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.2), value: publicTransitionKey)
            } else {
                switch model.step {
                case .opening:
                    Theme.ground.ignoresSafeArea()
                case let .connecting(address):
                    ConnectingView(address: address)
                case let .locked(address, user):
                    LockView(address: address, user: user)
                case let .signedIn(address, user):
                    MainView(address: address, user: user)
                default:
                    Theme.ground.ignoresSafeArea()
                }
            }
        }
        .tint(Theme.focus)
    }

    @ViewBuilder
    private var publicContent: some View {
        switch model.step {
        case .choose: ChooseLibraryView()
        case .address: ServerAddressView()
        case let .unencrypted(found): NotEncryptedView(found: found)
        case let .createAdministrator(address): SetupView(address: address)
        case let .signIn(address, reason): SignInView(address: address, reason: reason)
        case let .unreachable(address): UnreachableView(address: address)
        default: Theme.ground.ignoresSafeArea()
        }
    }

    private var publicTransitionKey: String? {
        switch model.step {
        case .choose: "choose"
        case .address: "address"
        case .unencrypted: "unencrypted"
        case .createAdministrator: "setup"
        case .signIn: "sign-in"
        case .unreachable: "unreachable"
        default: nil
        }
    }
}
