import Foundation

/**
 * Вік цілей на карті (як ThreatAge.java). Коли NEPTUN не відповідає, сервер віддає останню вдалу копію з позначкою
 * «stale»; а коли не відповідає сам сервер, на екрані лишаються давні цілі. В обох випадках це треба показати.
 */
enum ThreatAge {
    static let failMs = 60_000        // без зв'язку довше хвилини — цілі вже застарілі
    static let dropMs = 600_000       // старші за 10 хв не показуємо зовсім

    /** Коли насправді взято цілі (мс). age_s — вік за годинником сервера; at — час NEPTUN; без позначки — щойно. */
    static func dataAt(_ j: JObj, _ now: Int) -> Int {
        guard (j["stale"] as? NSNumber)?.boolValue == true else { return now }
        if let age = (j["age_s"] as? NSNumber)?.doubleValue, age >= 0 { return now - Int(age * 1000) }
        let at = AlertSource.parseIso(jstr(j, "at"))
        return at > 0 && at < now ? at : now
    }

    /** Скільки хвилин цілі застарілі (щонайменше 1); 0 — свіжі. */
    static func staleMin(_ dataAt: Int, _ stale: Bool, _ failed: Bool, _ now: Int) -> Int {
        let age = max(0, now - dataAt)
        if !stale && !(failed && age > failMs) { return 0 }
        return max(1, age / 60_000)
    }

    static func drop(_ dataAt: Int, _ now: Int) -> Bool { now - dataAt > dropMs }
}
