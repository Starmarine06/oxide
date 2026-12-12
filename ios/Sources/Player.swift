import AVFoundation
import AVKit
import MediaPlayer
import Shared
import UIKit

/// AVPlayer and the lock-screen controls. Kotlin calls this on the main thread.
final class Player: NSObject, AudioPlayer {
    var listener: AudioListener?

    private let player = AVPlayer()
    private var nowPlaying: [String: Any] = [:]
    private var duration = 0.0
    private var statusObserver: NSKeyValueObservation?
    private var itemObserver: NSKeyValueObservation?
    private var backgroundTask = UIBackgroundTaskIdentifier.invalid

    override init() {
        super.init()
        addRemoteCommands()
        let interval = CMTime(seconds: 0.5, preferredTimescale: 600)
        _ = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] _ in
            self?.report()
        }
        statusObserver = player.observe(\.timeControlStatus) { [weak self] _, _ in
            DispatchQueue.main.async {
                self?.report()
                self?.publish()
            }
        }
        let center = NotificationCenter.default
        center.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: nil, queue: .main) { [weak self] _ in
            self?.stayAwake()
            self?.listener?.onEnded()
        }
        center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            // Headphones came out; the system pauses by itself.
            if note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt
                == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue {
                self?.listener?.onInterrupted()
            }
        }
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            // Resume after a call or an alarm when the system says to.
            if note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt == AVAudioSession.InterruptionType.began.rawValue {
                self?.listener?.onInterrupted()
                return
            }
            guard let options = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt,
                  AVAudioSession.InterruptionOptions(rawValue: options).contains(.shouldResume)
            else { return }
            self?.play()
        }
    }

    func load(url: String, userAgent: String, title: String, artist: String, artwork: String?, duration: Double) {
        guard let link = URL(string: url) else {
            listener?.onError(message: "Bad audio link")
            return
        }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback)
            try session.setActive(true)
        } catch {
            listener?.onError(message: error.localizedDescription)
        }
        let asset = AVURLAsset(url: link, options: ["AVURLAssetHTTPHeaderFieldsKey": ["User-Agent": userAgent]])
        let item = AVPlayerItem(asset: asset)
        // AVPlayer can report twice the real length of these streams, so Kotlin passes it in.
        self.duration = duration
        if duration > 0 {
            item.forwardPlaybackEndTime = CMTime(seconds: duration, preferredTimescale: 600)
        }
        itemObserver = item.observe(\.status) { [weak self] item, _ in
            guard item.status == .failed else { return }
            DispatchQueue.main.async {
                let error = item.error as NSError?
                self?.listener?.onError(message: (error?.localizedDescription ?? "Could not play")
                    + " [\(error?.domain ?? "") \(error?.code ?? 0)]")
            }
        }
        nowPlaying = [
            MPMediaItemPropertyTitle: title,
            MPMediaItemPropertyArtist: artist,
            MPMediaItemPropertyPlaybackDuration: duration,
        ]
        player.replaceCurrentItem(with: item)
        player.play()
        publish()
        loadArtwork(artwork, for: title)
        sleepAgain()
    }

    func play() {
        player.play()
    }

    func showVideo() {
        let screen = VideoScreen()
        screen.player = player
        screen.updatesNowPlayingInfoCenter = false
        present(screen)
    }

    func pause() {
        player.pause()
    }

    func stop() {
        player.replaceCurrentItem(with: nil)
    }

    func seek(seconds: Double) {
        player.seek(to: CMTime(seconds: seconds, preferredTimescale: 600)) { [weak self] _ in
            DispatchQueue.main.async { self?.publish() }
        }
    }

    private var position: Double {
        let seconds = player.currentTime().seconds
        return seconds.isFinite ? seconds : 0
    }

    private func report() {
        guard let item = player.currentItem else {
            listener?.onProgress(position: 0, duration: 0, playing: false)
            return
        }
        let measured = item.duration.seconds
        listener?.onProgress(
            position: position,
            duration: duration > 0 ? duration : (measured.isFinite ? measured : 0),
            playing: player.timeControlStatus != .paused
        )
    }

    private func publish() {
        nowPlaying[MPNowPlayingInfoPropertyElapsedPlaybackTime] = position
        nowPlaying[MPNowPlayingInfoPropertyPlaybackRate] = player.timeControlStatus == .playing ? 1.0 : 0.0
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nowPlaying
    }

    private func loadArtwork(_ address: String?, for title: String) {
        guard let address, let url = URL(string: address) else { return }
        URLSession.shared.dataTask(with: url) { [weak self] data, _, _ in
            guard let data, let image = UIImage(data: data) else { return }
            DispatchQueue.main.async {
                // The song may have changed while the picture was loading.
                guard let self, self.nowPlaying[MPMediaItemPropertyTitle] as? String == title else { return }
                self.nowPlaying[MPMediaItemPropertyArtwork] =
                    MPMediaItemArtwork(boundsSize: image.size) { _ in image }
                self.publish()
            }
        }.resume()
    }

    /// Keeps the app running between songs while it is in the background.
    private func stayAwake() {
        sleepAgain()
        backgroundTask = UIApplication.shared.beginBackgroundTask { [weak self] in self?.sleepAgain() }
    }

    private func sleepAgain() {
        guard backgroundTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(backgroundTask)
        backgroundTask = .invalid
    }

    private func addRemoteCommands() {
        let commands = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ action: @escaping (Player) -> Void) {
            command.addTarget { [weak self] _ in
                guard let self else { return .commandFailed }
                action(self)
                return .success
            }
        }
        on(commands.playCommand) { $0.play() }
        on(commands.pauseCommand) { $0.pause() }
        on(commands.togglePlayPauseCommand) { $0.player.timeControlStatus == .paused ? $0.play() : $0.pause() }
        on(commands.nextTrackCommand) {
            $0.stayAwake()
            $0.listener?.onNext()
        }
        on(commands.previousTrackCommand) {
            $0.stayAwake()
            $0.listener?.onPrevious()
        }
        commands.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            self?.seek(seconds: event.positionTime)
            return .success
        }
    }
}

/// Detaches the player when closed, so the sound carries on.
private final class VideoScreen: AVPlayerViewController {
    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        if isBeingDismissed {
            let playing = player?.timeControlStatus != .paused
            let current = player
            player = nil
            if playing { current?.play() }
        }
    }
}
