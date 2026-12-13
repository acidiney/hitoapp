import SwiftUI

struct ChooseLibraryView: View {
    @Environment(AppModel.self) private var model
    @State private var showingPrivacy = false

    var body: some View {
        Screen {
            VStack(alignment: .leading, spacing: 6) {
                Heading(title: "Welcome to Hito")
                Text("Connect to a Hito server to listen to your music.").foregroundStyle(Theme.soft)
            }
            PrimaryButton(title: "Connect to a server") { model.chooseServer() }
            TextAction(title: "Privacy policy") { showingPrivacy = true }
        }
        .sheet(isPresented: $showingPrivacy) { PrivacyPolicyView() }
    }
}
