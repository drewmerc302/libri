import Foundation
import NaturalLanguage
import SwiftUI
import Translation
import LibriKit

/// Apple's Translation framework behind libri's `Translation` class (Kotlin: libri.app.platform.Translation, which calls the
/// `TranslationBridge` interface this implements; registered at startup in LibriApp).
///
/// A translation session comes two ways. From iOS 26 an app can make one for languages that are already installed
/// (`TranslationSession(installedSource:target:)`), no view needed. On every iOS the system hands one to a SwiftUI
/// `.translationTask`: that is the only way to download a language (the system shows its own sheet) and the way translation
/// runs before iOS 26 or for a language not yet installed. `LibriTranslationHost` below is the hidden view that provides it;
/// LibriApp puts it behind the app's content.
final class LibriTranslation: NSObject, TranslationBridge {
    static let shared = LibriTranslation()

    /// Jobs that need a session from `.translationTask`, one at a time.
    @MainActor let host = TranslationHostModel()

    private let availability = LanguageAvailability()
    private let english = Locale.Language(identifier: "en")
    private let lock = NSLock()
    private var supported: [String] = []

    /// What `languages()` answers before the system has said which it supports (it answers asynchronously).
    private static let fallback = ["ar", "de", "en", "es", "fr", "hi", "id", "it", "ja", "ko", "nl", "pl", "pt", "ru", "th", "tr", "uk", "vi", "zh-Hans", "zh-Hant"]

    private override init() {
        super.init()
        Task { _ = await self.loadSupported() }
    }

    private func loadSupported() async -> [String] {
        let list = await availability.supportedLanguages.map { $0.minimalIdentifier }.sorted()
        lock.withLock { supported = list }
        return list
    }

    // MARK: TranslationBridge

    func languages() -> [String] {
        lock.lock(); defer { lock.unlock() }
        return supported.isEmpty ? LibriTranslation.fallback : supported
    }

    func detect(text: String, callback: BridgeCallback) {
        let recognizer = NLLanguageRecognizer()
        recognizer.processString(text)
        if let best = recognizer.languageHypotheses(withMaximum: 1).first, best.key != .undetermined {
            callback.done(values: [best.key.rawValue, String(best.value)])
        } else {
            callback.done(values: ["und", "0"])
        }
    }

    func downloaded(callback: BridgeCallback) {
        Task {
            var have: [String] = ["en"]
            let all = await self.loadSupported()
            for code in all where code != "en" {
                let status = await self.availability.status(from: Locale.Language(identifier: code), to: self.english)
                if status == .installed { have.append(code) }
            }
            callback.done(values: have)
        }
    }

    func download(language: String, callback: BridgeCallback) {
        if language == "en" { callback.done(values: []); return }
        Task { @MainActor in
            self.host.submit(source: Locale.Language(identifier: language), target: self.english) { session in
                do {
                    try await session.prepareTranslation()
                    callback.done(values: [])
                } catch {
                    callback.failed(message: error.localizedDescription)
                }
            }
        }
    }

    func remove(language: String, callback: BridgeCallback) {
        // Apple has no call that deletes a language.
        callback.failed(message: "iOS does not let an app delete a translation language. Delete it in Settings, in the Translate section, under Downloaded Languages.")
    }

    func translate(text: String, from: String, to: String, callback: BridgeCallback) {
        let source = Locale.Language(identifier: from)
        let target = Locale.Language(identifier: to)
        Task {
            if #available(iOS 26.0, *) {
                // Installed languages need no view: a session made for the pair.
                if await self.availability.status(from: source, to: target) == .installed {
                    do {
                        let session = TranslationSession(installedSource: source, target: target)
                        let response = try await session.translate(text)
                        callback.done(values: [response.targetText])
                        return
                    } catch {
                        // Fall through to the view's session, which can also say what is wrong.
                    }
                }
            }
            await MainActor.run {
                self.host.submit(source: source, target: target) { session in
                    do {
                        let response = try await session.translate(text)
                        callback.done(values: [response.targetText])
                    } catch {
                        callback.failed(message: error.localizedDescription)
                    }
                }
            }
        }
    }
}

/// The jobs waiting for a `.translationTask` session. Each is run with the session the system hands over for its language
/// pair, one at a time.
@MainActor
final class TranslationHostModel: ObservableObject {
    private struct Job {
        let source: Locale.Language
        let target: Locale.Language
        let run: (TranslationSession) async -> Void
    }

    @Published var configuration: TranslationSession.Configuration?
    private var queue: [Job] = []
    private var current: Job?

    func submit(source: Locale.Language, target: Locale.Language, run: @escaping (TranslationSession) async -> Void) {
        queue.append(Job(source: source, target: target, run: run))
        startNext()
    }

    private func startNext() {
        guard current == nil, !queue.isEmpty else { return }
        let job = queue.removeFirst()
        current = job
        configuration = TranslationSession.Configuration(source: job.source, target: job.target)
    }

    /// Called by the view when the system gives a session for `configuration`.
    func handle(_ session: TranslationSession) async {
        guard let job = current else { return }
        await job.run(session)
        current = nil
        // Cleared so the next job's configuration is a change even when it is the same pair.
        configuration = nil
        startNext()
    }
}

/// Invisible; behind the app's content, it is where the system gives out translation sessions.
struct LibriTranslationHost: View {
    @ObservedObject var model: TranslationHostModel

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .translationTask(model.configuration) { session in
                await model.handle(session)
            }
    }
}
