import PassManagerKit
import SwiftUI
import UIKit

@main
struct PassManagerApp: App {
    @StateObject private var session = AppSession()

    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(session)
        }
    }
}

struct RootView: View {
    @EnvironmentObject private var session: AppSession
    @Environment(\.scenePhase) private var scenePhase
    /// Whether the screen is being recorded, AirPlayed or mirrored. Read when the view appears
    /// and kept current by the system's notification, both on the main actor.
    @State private var isCaptured = false

    var body: some View {
        Group {
            switch session.phase {
            case .empty: CreateVaultView()
            case .locked: LockView()
            case .unlocked: VaultListView()
            }
        }
        // The system's own redaction, for the places it draws this app without asking it:
        // the always-on display and the lock screen's previews.
        .privacySensitive()
        // A screenshot cannot be refused on iOS the way FLAG_SECURE refuses one on Android,
        // but a recording can be answered: the system says when one starts, and the vault
        // stays behind the shield until it says the recording has stopped.
        .onAppear { captureChanged() }
        .onReceive(NotificationCenter.default.publisher(for: UIScreen.capturedDidChangeNotification)) { _ in
            captureChanged()
        }
        .onChange(of: scenePhase) { phase in
            // Covered first. `.inactive` is the state the app switcher puts an app in *before*
            // it takes the picture it will show there, and the lock below only happens on
            // `.background`, after it — so without the shield the switcher keeps a readable
            // image of whatever entry was open for as long as the app stays in its list.
            PrivacyShield.shared.update(covered: phase != .active || isCaptured, recording: isCaptured)
            // Leaving the app locks it. The vault key lives in memory only while the app
            // is in front, so backgrounding it destroys the key rather than merely hiding
            // the screen.
            if phase == .background { session.lock() }
        }
    }

    @MainActor
    private func captureChanged() {
        let captured = UIScreen.main.isCaptured
        isCaptured = captured
        PrivacyShield.shared.update(covered: scenePhase != .active || captured, recording: captured)
    }
}

/// A window of its own, above everything this application can put on screen.
///
/// A window rather than an overlay on the root view, because an overlay covers the root view
/// and nothing else: a sheet, and the full-screen attachment viewer — the screen most likely
/// to be showing a scan of a passport — are presented *above* the root, and would sit on top
/// of any cover drawn there. A window one level above alerts is above all of them.
@MainActor
final class PrivacyShield {
    static let shared = PrivacyShield()

    private var window: UIWindow?
    private var showsRecordingNote = false

    func update(covered: Bool, recording: Bool) {
        guard covered else {
            window?.isHidden = true
            window = nil
            return
        }
        if window != nil && showsRecordingNote == recording { return }
        guard let scene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first else { return }

        let shield = window ?? UIWindow(windowScene: scene)
        shield.windowLevel = UIWindow.Level.alert + 1
        shield.rootViewController = UIHostingController(rootView: PrivacyCover(recording: recording))
        shield.isHidden = false
        window = shield
        showsRecordingNote = recording
    }
}

/// What is shown instead of the vault when the vault should not be seen.
struct PrivacyCover: View {
    /// True when the screen is being recorded or mirrored. Then the person may be looking
    /// straight at this, and is owed a sentence saying why the vault has gone.
    let recording: Bool

    var body: some View {
        ZStack {
            Palette.background.ignoresSafeArea()
            VStack(spacing: 16) {
                Image(systemName: "lock.fill")
                    .font(.system(size: 44))
                    .foregroundStyle(Palette.primary)
                if recording {
                    Text("Hidden while the screen is being recorded or mirrored.")
                        .font(.subheadline)
                        .foregroundStyle(Palette.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 32)
                }
            }
        }
    }
}

/// First run: there is no vault, so one is created.
struct CreateVaultView: View {
    @EnvironmentObject private var session: AppSession
    @State private var passphrase = ""
    @State private var confirmation = ""

    private var canCreate: Bool {
        // The core's rule (ADR-0012): counted in code points, the same way on every platform,
        // which `String.count` is not.
        PassphrasePolicy.shared.accepts(text: passphrase) && passphrase == confirmation
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Create your vault")
                        .font(.largeTitle.weight(.semibold))
                    Text("Everything stays on this device. There is no account and no server.")
                        .font(.subheadline)
                        .foregroundStyle(Palette.onSurfaceVariant)
                }
                .padding(.top, 32)

                PanelField(label: "Passphrase", text: $passphrase, secure: true)
                PanelField(label: "Repeat it", text: $confirmation, secure: true)

                // Said plainly, once, before anything exists to lose. There is genuinely no
                // recovery: the key is derived from this and stored nowhere.
                Text("If you forget this passphrase, the vault cannot be opened by anyone, including us. There is no reset.")
                    .font(.footnote)
                    .foregroundStyle(Palette.onSurfaceVariant)

                if !passphrase.isEmpty && !PassphrasePolicy.shared.accepts(text: passphrase) {
                    Text("At least \(PassphrasePolicy.shared.MinLength) characters.")
                        .font(.footnote)
                        .foregroundStyle(Palette.error)
                } else if !confirmation.isEmpty && passphrase != confirmation {
                    Text("The two do not match.")
                        .font(.footnote)
                        .foregroundStyle(Palette.error)
                }

                PillButton(title: "Create vault", enabled: canCreate) {
                    session.create(passphrase: passphrase)
                    passphrase = ""
                    confirmation = ""
                }

                if let failure = session.failure {
                    Text(failure).font(.footnote).foregroundStyle(Palette.error)
                }
            }
            .padding(20)
        }
        .background(Palette.background.ignoresSafeArea())
    }
}

struct LockView: View {
    @EnvironmentObject private var session: AppSession
    @State private var passphrase = ""
    @State private var confirmingReset = false
    /// Prompted once when the screen first appears, and not again on every redraw.
    @State private var promptedOnce = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Image(systemName: "lock.fill")
                    .font(.system(size: 44))
                    .foregroundStyle(Palette.primary)
                    .padding(.top, 48)

                Text("Vault locked")
                    .font(.largeTitle.weight(.semibold))

                PanelField(label: "Passphrase", text: $passphrase, secure: true)

                PillButton(title: "Unlock", enabled: !passphrase.isEmpty) {
                    session.unlock(passphrase: passphrase)
                    passphrase = ""
                }

                if session.biometricsEnabled {
                    Button {
                        session.unlockWithBiometrics()
                    } label: {
                        Label("Unlock with \(session.biometricName)", systemImage: "faceid")
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                    }
                    .foregroundStyle(Palette.primary)
                    .overlay(
                        RoundedRectangle(cornerRadius: Metrics.pill, style: .continuous)
                            .stroke(Palette.primary, lineWidth: 1)
                    )
                }

                if let failure = session.failure {
                    Text(failure).font(.footnote).foregroundStyle(Palette.error)
                }

                Button("Forgotten passphrase") { confirmingReset = true }
                    .font(.footnote)
                    .foregroundStyle(Palette.onSurfaceVariant)
            }
            .padding(20)
        }
        .background(Palette.background.ignoresSafeArea())
        .onAppear {
            // Offered immediately, because the whole point is not having to type a long
            // passphrase. Once only: re-prompting after a cancel would trap someone who
            // wants to type it instead.
            guard !promptedOnce, session.biometricsEnabled else { return }
            promptedOnce = true
            session.unlockWithBiometrics()
        }
        .alert("Delete this vault?", isPresented: $confirmingReset) {
            Button("Delete", role: .destructive) { session.startOver() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("A vault cannot be opened without its passphrase. Deleting it and starting again is the only option, and everything in it is lost.")
        }
    }
}
