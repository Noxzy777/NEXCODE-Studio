package com.x4r.nexcode.core.agent

/** Visible, user-controlled lifecycle of an AI coding task. */
enum class AgentStepStatus { PENDING, WAITING_APPROVAL, RUNNING, DONE, FAILED, SKIPPED, BLOCKED }
enum class AgentStepKind { DISCOVER, PLAN, PROPOSE_DIFF, APPLY, VERIFY }

data class AgentStep(
    val id: String,
    val kind: AgentStepKind,
    val title: String,
    val detail: String,
    val status: AgentStepStatus = AgentStepStatus.PENDING,
    val needsApproval: Boolean = false,
    val approved: Boolean = false,
    val error: String? = null
)

data class AgentCheckpoint(
    val id: String,
    val label: String,
    /** workspace-relative path -> content before the change. */
    val snapshots: Map<String, String>
)

data class AgentPlan(
    val id: String,
    val goal: String,
    val steps: List<AgentStep>,
    val checkpoints: List<AgentCheckpoint> = emptyList(),
    val providerConfigured: Boolean = false,
    val cancelled: Boolean = false,
    val summary: String = "",
    val filesAnalyzed: Int = 0,
    val filesOmitted: Int = 0
) {
    val currentStep: AgentStep?
        get() = steps.firstOrNull { it.status == AgentStepStatus.RUNNING }
            ?: steps.firstOrNull { it.status == AgentStepStatus.PENDING || it.status == AgentStepStatus.WAITING_APPROVAL }

    val isDone: Boolean
        get() = steps.all { it.status == AgentStepStatus.DONE || it.status == AgentStepStatus.SKIPPED }

    val isBlocked: Boolean
        get() = !providerConfigured && steps.any { it.status == AgentStepStatus.BLOCKED }

    val hasFailure: Boolean get() = steps.any { it.status == AgentStepStatus.FAILED }
}

object AgentPlanner {
    private const val MAX_ERROR_LENGTH = 1_000

    /** Builds the standard workspace-aware coding plan. No provider means no executable steps. */
    fun planForGoal(goal: String, providerConfigured: Boolean): AgentPlan {
        val initial = if (providerConfigured) AgentStepStatus.PENDING else AgentStepStatus.BLOCKED
        return AgentPlan(
            id = "plan-${System.currentTimeMillis()}",
            goal = goal.trim(),
            providerConfigured = providerConfigured,
            steps = listOf(
                AgentStep("s1", AgentStepKind.DISCOVER, "Analisar workspace", "Ler arquivos e mapa do projeto.", status = initial),
                AgentStep("s2", AgentStepKind.PLAN, "Planejar alterações", "Explicar a estratégia antes de propor mudanças.", status = initial),
                AgentStep("s3", AgentStepKind.PROPOSE_DIFF, "Preparar diffs", "Gerar propostas para todos os arquivos afetados.", status = initial),
                AgentStep("s4", AgentStepKind.APPLY, "Revisar e aplicar", "Exige aprovação explícita dos hunks antes de gravar.", status = initial, needsApproval = true),
                AgentStep("s5", AgentStepKind.VERIFY, "Verificar alterações", "Executar diagnósticos locais nos arquivos modificados.", status = initial)
            )
        )
    }

    /** Starts only the first pending step; approval and provider gates are enforced here. */
    fun startNextStep(plan: AgentPlan): AgentPlan {
        if (plan.cancelled || !plan.providerConfigured || plan.steps.any { it.status == AgentStepStatus.RUNNING }) return plan
        val idx = plan.steps.indexOfFirst { it.status == AgentStepStatus.PENDING }
        if (idx < 0) return plan
        val step = plan.steps[idx]
        if (step.needsApproval && !step.approved) {
            return updateStep(plan, step.id) { it.copy(status = AgentStepStatus.WAITING_APPROVAL) }
        }
        return updateStep(plan, step.id) { it.copy(status = AgentStepStatus.RUNNING) }
    }

    /** Approval is accepted only for a step that is explicitly waiting. */
    fun approveStep(plan: AgentPlan, stepId: String): AgentPlan {
        if (plan.cancelled) return plan
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return plan
        if (step.status != AgentStepStatus.WAITING_APPROVAL || !step.needsApproval) return plan
        return updateStep(plan, stepId) { it.copy(approved = true, status = AgentStepStatus.PENDING) }
    }

    fun completeStep(plan: AgentPlan, stepId: String): AgentPlan {
        if (plan.cancelled) return plan
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return plan
        if (step.status != AgentStepStatus.RUNNING) return plan
        return updateStep(plan, stepId) { it.copy(status = AgentStepStatus.DONE, error = null) }
    }

    fun failStep(plan: AgentPlan, stepId: String, error: String): AgentPlan {
        if (plan.cancelled) return plan
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return plan
        if (step.status !in setOf(AgentStepStatus.RUNNING, AgentStepStatus.PENDING, AgentStepStatus.WAITING_APPROVAL)) return plan
        return updateStep(plan, stepId) { it.copy(status = AgentStepStatus.FAILED, error = error.take(MAX_ERROR_LENGTH)) }
    }

    fun skipStep(plan: AgentPlan, stepId: String): AgentPlan {
        if (plan.cancelled) return plan
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return plan
        if (step.status !in setOf(AgentStepStatus.PENDING, AgentStepStatus.WAITING_APPROVAL, AgentStepStatus.BLOCKED)) return plan
        return updateStep(plan, stepId) { it.copy(status = AgentStepStatus.SKIPPED) }
    }

    fun reopenStep(plan: AgentPlan, stepId: String): AgentPlan {
        if (plan.cancelled) return plan
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return plan
        if (step.status !in setOf(AgentStepStatus.DONE, AgentStepStatus.FAILED, AgentStepStatus.SKIPPED)) return plan
        return updateStep(plan, stepId) { it.copy(status = AgentStepStatus.PENDING, approved = false, error = null) }
    }

    fun cancel(plan: AgentPlan): AgentPlan = if (plan.cancelled) plan else plan.copy(cancelled = true)

    fun withSummary(plan: AgentPlan, summary: String, filesAnalyzed: Int, filesOmitted: Int): AgentPlan =
        plan.copy(summary = summary.take(4_000), filesAnalyzed = filesAnalyzed.coerceAtLeast(0), filesOmitted = filesOmitted.coerceAtLeast(0))

    fun addCheckpoint(plan: AgentPlan, checkpoint: AgentCheckpoint): AgentPlan =
        plan.copy(checkpoints = plan.checkpoints + checkpoint)

    /** Restores the file contents captured by [checkpointId]; returns path -> content to restore. */
    fun rewind(plan: AgentPlan, checkpointId: String): Map<String, String> =
        plan.checkpoints.firstOrNull { it.id == checkpointId }?.snapshots ?: emptyMap()

    private fun updateStep(plan: AgentPlan, stepId: String, transform: (AgentStep) -> AgentStep): AgentPlan =
        plan.copy(steps = plan.steps.map { if (it.id == stepId) transform(it) else it })
}
