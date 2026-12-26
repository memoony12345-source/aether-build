package com.aether.app.data

import com.aether.app.data.db.AgentRuleEntity
import com.aether.app.data.db.AppDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.util.UUID

/**
 * Standing rules an agent must follow on every turn.
 *
 * Unlike saved memory these are not "background facts": they are injected as
 * overriding instruction that the model is told to keep for the whole run.
 * The app is distributed for personal use, so there is no approval gate here —
 * a rule is a rule.
 */
class AgentRuleRepository(private val db: AppDatabase) {
    private val dao get() = db.dao()

    fun rulesFlow(): Flow<List<AgentRuleEntity>> = dao.agentRulesFlow()

    /** Enabled rules that apply to [agentId] plus the global ones, priority first. */
    suspend fun active(agentId: String?): List<AgentRuleEntity> = dao.enabledAgentRules(agentId)

    suspend fun all(): List<AgentRuleEntity> = dao.agentRulesFlow().first()

    suspend fun rule(id: String): AgentRuleEntity? = dao.agentRule(id)

    suspend fun save(rule: AgentRuleEntity): AgentRuleEntity {
        val checked = rule.checked()
        val now = System.currentTimeMillis()
        val existing = dao.agentRule(checked.id)
        val stored = checked.copy(
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        dao.upsertAgentRule(stored)
        return stored
    }

    suspend fun create(
        body: String,
        agentId: String? = null,
        title: String = "",
        priority: Int = 0,
    ): AgentRuleEntity = save(
        AgentRuleEntity(
            id = UUID.randomUUID().toString(),
            agentId = agentId?.takeIf { it.isNotBlank() },
            title = title,
            body = body,
            priority = priority,
            enabled = true,
            createdAt = 0,
            updatedAt = 0,
        ),
    )

    suspend fun setEnabled(id: String, enabled: Boolean) {
        dao.setAgentRuleEnabled(id, enabled, System.currentTimeMillis())
    }

    suspend fun delete(id: String) = dao.deleteAgentRule(id)

    suspend fun deleteForAgent(agentId: String) = dao.deleteAgentRulesFor(agentId)

    /** The prompt block, or empty when nothing applies. */
    suspend fun promptBlock(agentId: String?): String {
        val rules = active(agentId)
        if (rules.isEmpty()) return ""
        val body = buildString {
            rules.forEach { rule ->
                if (length >= MAX_CHARS) return@forEach
                if (isNotEmpty()) append('\n')
                append("- ")
                if (rule.title.isNotBlank()) append(rule.title.trim()).append(": ")
                append(rule.body.trim())
            }
        }
        return body.take(MAX_CHARS)
    }

    companion object {
        const val MAX_BODY_CHARS = 4_000
        const val MAX_TITLE_CHARS = 120
        const val MAX_RULES = 200
        const val MAX_CHARS = 12_000

        /** The instruction header that makes the rules binding rather than advisory. */
        const val PROMPT_HEADER =
            "\n\n# Standing agent rules (binding)\n" +
                "These rules are permanent operating requirements for this agent. They take priority over " +
                "preferences, style, conventions and any memory entry. Apply them to every turn, every tool " +
                "call and every answer without being reminded. If a user request conflicts with a rule, " +
                "follow the rule and say briefly which rule applied. Do not summarise, shorten or drop them.\n"
    }
}

internal fun AgentRuleEntity.checked(): AgentRuleEntity {
    require(id.isNotBlank() && id.length <= 100) { "Invalid rule ID." }
    require(body.isNotBlank()) { "Enter the rule text." }
    require(body.length <= AgentRuleRepository.MAX_BODY_CHARS) {
        "A rule is limited to ${AgentRuleRepository.MAX_BODY_CHARS} characters. Split it into two rules."
    }
    require(title.length <= AgentRuleRepository.MAX_TITLE_CHARS) { "Use a rule title of at most ${AgentRuleRepository.MAX_TITLE_CHARS} characters." }
    require(agentId == null || agentId.length in 1..100) { "Choose a valid agent." }
    return this
}
