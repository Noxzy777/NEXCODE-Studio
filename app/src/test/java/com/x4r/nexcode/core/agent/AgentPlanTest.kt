package com.x4r.nexcode.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPlanTest {

    @Test fun `plan without provider is blocked on every step`() {
        val plan = AgentPlanner.planForGoal("Trocar o texto do botão", providerConfigured = false)
        assertEquals(5, plan.steps.size)
        assertTrue(plan.steps.all { it.status == AgentStepStatus.BLOCKED })
        assertTrue(plan.isBlocked)
    }

    @Test fun `step cannot be completed before it is running`() {
        val plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        val completed = AgentPlanner.completeStep(plan, "s1")
        assertEquals(AgentStepStatus.PENDING, completed.steps.first().status)
    }

    @Test fun `apply step waits for explicit approval after proposal generation`() {
        var plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        plan = AgentPlanner.startNextStep(plan)
        assertEquals(AgentStepStatus.RUNNING, plan.steps[0].status)
        plan = AgentPlanner.completeStep(plan, "s1")
        plan = AgentPlanner.startNextStep(plan)
        plan = AgentPlanner.completeStep(plan, "s2")
        plan = AgentPlanner.startNextStep(plan)
        plan = AgentPlanner.completeStep(plan, "s3")
        plan = AgentPlanner.startNextStep(plan)
        assertEquals(AgentStepStatus.WAITING_APPROVAL, plan.steps[3].status)
        assertEquals(AgentStepStatus.WAITING_APPROVAL, plan.currentStep?.status)
    }

    @Test fun `approval permits the waiting step to start`() {
        var plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        repeat(3) { index ->
            plan = AgentPlanner.startNextStep(plan)
            plan = AgentPlanner.completeStep(plan, "s${index + 1}")
        }
        plan = AgentPlanner.startNextStep(plan)
        plan = AgentPlanner.approveStep(plan, "s4")
        assertEquals(AgentStepStatus.PENDING, plan.steps[3].status)
        plan = AgentPlanner.startNextStep(plan)
        assertEquals(AgentStepStatus.RUNNING, plan.steps[3].status)
    }

    @Test fun `unknown step cannot be approved or completed`() {
        val plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        assertEquals(plan, AgentPlanner.approveStep(plan, "missing"))
        assertEquals(plan, AgentPlanner.completeStep(plan, "missing"))
    }

    @Test fun `checkpoint rewind returns the captured contents`() {
        val plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        val checkpoint = AgentCheckpoint("cp1", "antes de aplicar", mapOf("app/Main.kt" to "fun main() {}"))
        val withCp = AgentPlanner.addCheckpoint(plan, checkpoint)
        assertEquals(mapOf("app/Main.kt" to "fun main() {}"), AgentPlanner.rewind(withCp, "cp1"))
        assertTrue(AgentPlanner.rewind(withCp, "missing").isEmpty())
    }

    @Test fun `failing a running step records a bounded error`() {
        var plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        plan = AgentPlanner.startNextStep(plan)
        plan = AgentPlanner.failStep(plan, "s1", "provedor respondeu 401")
        assertEquals(AgentStepStatus.FAILED, plan.steps[0].status)
        assertEquals("provedor respondeu 401", plan.steps[0].error)
    }

    @Test fun `cancelled plan never starts a step`() {
        val plan = AgentPlanner.cancel(AgentPlanner.planForGoal("x", providerConfigured = true))
        assertTrue(plan.cancelled)
        assertTrue(AgentPlanner.startNextStep(plan).steps.none { it.status == AgentStepStatus.RUNNING })
    }

    @Test fun `cancelled plan cannot be marked done by later completion`() {
        val plan = AgentPlanner.cancel(AgentPlanner.planForGoal("x", providerConfigured = true))
        assertEquals(plan, AgentPlanner.completeStep(plan, "s1"))
    }

    @Test fun `checkpoint rewind can reopen apply and verification steps`() {
        var plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        repeat(5) { index ->
            plan = AgentPlanner.startNextStep(plan)
            if (plan.steps[index].status == AgentStepStatus.WAITING_APPROVAL) {
                plan = AgentPlanner.approveStep(plan, plan.steps[index].id)
                plan = AgentPlanner.startNextStep(plan)
            }
            plan = AgentPlanner.completeStep(plan, "s${index + 1}")
        }
        plan = AgentPlanner.reopenStep(plan, "s4")
        plan = AgentPlanner.reopenStep(plan, "s5")
        assertEquals(AgentStepStatus.PENDING, plan.steps[3].status)
        assertEquals(AgentStepStatus.PENDING, plan.steps[4].status)
        plan = AgentPlanner.startNextStep(plan)
        assertEquals(AgentStepStatus.WAITING_APPROVAL, plan.steps[3].status)
    }

    @Test fun `plan is done only when every step is done or skipped`() {
        var plan = AgentPlanner.planForGoal("x", providerConfigured = true)
        assertFalse(plan.isDone)
        repeat(5) { index ->
            plan = AgentPlanner.startNextStep(plan)
            if (plan.steps[index].status == AgentStepStatus.WAITING_APPROVAL) {
                plan = AgentPlanner.approveStep(plan, plan.steps[index].id)
                plan = AgentPlanner.startNextStep(plan)
            }
            plan = AgentPlanner.completeStep(plan, "s${index + 1}")
        }
        assertTrue(plan.isDone)
    }
}
