package cn.shitu.domain

sealed interface EntityId { val value: String }

private fun checkKey(value: String) {
    require(value.isNotBlank() && value.length <= 192 && value.none { it.isISOControl() })
    require(java.text.Normalizer.isNormalized(value, java.text.Normalizer.Form.NFC))
    require(value.encodeToByteArray(throwOnInvalidSequence = true).isNotEmpty())
}

@JvmInline value class WorldId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class PersonId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class OrganizationId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class PositionId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class AppointmentId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class MatterId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class EventId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class TaskId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class CommandId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class EvidenceId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class FactId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class FactVersionId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class RankId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class RankAssignmentId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class RegionId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class DepartmentId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class CompetitionRoundId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class LedgerEntryId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class RunId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class PendingDecisionId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class AssessmentId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class RuleId(override val value: String) : EntityId { init { checkKey(value) } }
@JvmInline value class NoticeId(override val value: String) : EntityId { init { checkKey(value) } }

@JvmInline value class RuleVersion(val value: Int) { init { require(value > 0) } }
@JvmInline value class WorldVersion(val value: Long) {
    init { require(value >= 0) }
    fun next() = WorldVersion(Math.addExact(value, 1L))
}

data class EntityRef<T : EntityId>(val id: T)
