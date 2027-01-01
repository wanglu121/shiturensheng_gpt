package cn.shitu.game

import cn.shitu.domain.*
import cn.shitu.simulation.*

internal fun labRules(actor: PersonId) = listOf(
    DecisionRule(TaskId("record"), actor, 1, "收到一份模拟记录，请选择处理方式。", Reply.entries.toSet()),
    DecisionRule(TaskId("appendix"), actor, 2, "另有一份模拟附件需要回应。", Reply.entries.toSet())
)
