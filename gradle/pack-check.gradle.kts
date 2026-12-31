import groovy.json.JsonSlurper
import java.security.MessageDigest

val packCheck by tasks.registering {
    group = "verification"
    description = "Validate the M0 development fixture, trace references and integrity."
    val manifest = file("config/ProductPackManifest.json")
    val decisions = file("docs/DesignDecisionManifest.json")
    val matrix = file("docs/traceability.csv")
    val fixture = file("app/src/debug/assets/notice.json")
    val report = layout.buildDirectory.file("reports/pack-check.txt")
    inputs.files(manifest, decisions, matrix, fixture)
    outputs.file(report)
    doLast {
        val json = JsonSlurper()
        val pack = json.parse(manifest, "UTF-8") as Map<*, *>
        val notice = json.parse(fixture, "UTF-8") as Map<*, *>
        val rows = matrix.readLines().drop(1).map { it.substringBefore(',') }
        check(rows.distinct().size == rows.size)
        for ((group, count) in mapOf("R" to 25, "UX" to 10)) {
            for (i in 1..count) check(group + i.toString().padStart(2, '0') in rows)
        }
        val design = json.parse(decisions, "UTF-8") as Map<*, *>
        val items = design["decisions"] as List<*>
        check(items.isNotEmpty() && items.all { (it as Map<*, *>)["requirementId"] in rows })
        check(pack["scope"] == "DEVELOPMENT_ONLY" && notice["scope"] == pack["scope"])
        check(pack["file"] == fixture.relativeTo(projectDir).invariantSeparatorsPath)
        check(pack["schemaVersion"] == 1 && pack["ruleVersion"] == 1 && notice["schemaVersion"] == 1)
        check(notice["worldId"] == pack["packId"])
        check(notice.keys == setOf("schemaVersion", "scope", "worldId", "actorId", "seedHex", "year", "month", "noticeId", "title", "body"))
        for (key in listOf("worldId", "actorId", "noticeId", "title", "body")) {
            check((notice[key] as String).isNotBlank())
        }
        check((notice["year"] as Int) > 0 && (notice["month"] as Int) in 1..12)
        check(Regex("[0-9a-f]{16}").matches(notice["seedHex"] as String))
        val canonical = fixture.readLines().joinToString(10.toChar().toString())
        val hash = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray())
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        check(hash == pack["sha256"]) { "Fixture integrity mismatch" }
        val required = pack["required"] as Map<*, *>
        check(required.keys == "RANK ENTRY TENURE ORG POST AUTH APPOINT CAREER ASSESS DISCIPLINE MATTER CONTENT INCIDENT FAMILY ECONOMY REGION RESOURCE AI PERFORMANCE".split(" ").toSet())
        check(required.values.all { it == "CONFIG_REQUIRED" })
        val summary = "DEVELOPMENT_ONLY  schema=1  hash=$hash  references=${items.size}  rows=${rows.size}  release=BLOCKED (${required.size} CONFIG_REQUIRED)"
        report.get().asFile.apply { parentFile.mkdirs(); writeText(summary) }
        logger.lifecycle(summary)
    }
}

tasks.named("check") { dependsOn(packCheck) }
