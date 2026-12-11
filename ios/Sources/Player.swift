import AVFoundation
import MediaPlayer

@MainActor
final class Player: ObservableObject {
    private let player = AVPlayer()

    init() {
        let commands = MPRemoteCommandCenter.shared()
        commands.playCommand.addTarget { [weak self] _ in
            self?.player.play()
            return .success
        }
        commands.pauseCommand.addTarget { [weak self] _ in
            self?.player.pause()
            return .success
        }
    }

    func play(_ url: URL, userAgent: String, title: String) throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playback)
        try session.setActive(true)
        let asset = AVURLAsset(url: url, options: ["AVURLAssetHTTPHeaderFieldsKey": ["User-Agent": userAgent]])
        player.replaceCurrentItem(with: AVPlayerItem(asset: asset))
        player.play()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = [MPMediaItemPropertyTitle: title]
    }

    func toggle() {
        player.timeControlStatus == .paused ? player.play() : player.pause()
    }
}
