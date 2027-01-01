import Foundation

/// 定时要做的事。到点按墙上的时间算，电脑睡醒后过了点的马上补上。
@MainActor public final class Jobs {
    private struct Job {
        var gap: @MainActor () -> TimeInterval
        var work: @MainActor () async -> Void
        var due: Date
        var running = false
        var again = false
        /// 同一条道上的一次只做一件，免得同时开几个官方程序。
        var lane: String?
    }

    private var jobs: [String: Job] = [:]
    private var loop: Task<Void, Never>?

    public init() {}

    public var names: Set<String> { Set(jobs.keys) }

    public func every(_ gap: @autoclosure @escaping @MainActor () -> TimeInterval, _ name: String, after delay: TimeInterval = 0, lane: String? = nil, _ work: @escaping @MainActor () async -> Void) {
        jobs[name] = Job(gap: gap, work: work, due: .now + delay, lane: lane)
    }

    public func drop(_ name: String) { jobs[name] = nil }

    /// 马上做一次。正在做的，做完再来一次。
    public func wake(_ name: String) {
        guard let job = jobs[name] else { return }
        if job.running { jobs[name]?.again = true } else { jobs[name]?.due = .now }
        tick()
    }

    public func start() {
        guard loop == nil else { return }
        loop = Task { [weak self] in
            while !Task.isCancelled {
                guard let rest = self?.tick() else { return }
                // 差一秒没关系，让系统把几件事凑到一起醒
                try? await Task.sleep(for: .seconds(rest), tolerance: .seconds(1))
            }
        }
    }

    public func stop() {
        loop?.cancel()
        loop = nil
    }

    /// 把到点的都开始做，返回离下一件还有几秒。
    @discardableResult private func tick() -> Double {
        let now = Date.now
        for (name, job) in jobs.sorted(by: { $0.value.due < $1.value.due }) where job.due <= now && !job.running {
            if let lane = job.lane, jobs.values.contains(where: { $0.running && $0.lane == lane }) { continue }
            jobs[name]?.running = true
            Task { [weak self] in
                await job.work()
                self?.finish(name)
            }
        }
        let next = jobs.values.filter { !$0.running }.map(\.due).min() ?? now + 60
        return min(max(next.timeIntervalSinceNow, 1), 60)
    }

    private func finish(_ name: String) {
        guard let job = jobs[name] else { return }
        jobs[name]?.running = false
        jobs[name]?.due = job.again ? .now : .now + job.gap()
        jobs[name]?.again = false
        if loop != nil { tick() }
    }
}
