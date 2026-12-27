package com.dailydraft.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingMilestoneTest {

    @Test
    fun zeroWordsStartsAtBeginningOfTaskOne() {
        val state = WritingMilestone.evaluate(0)
        assertEquals(0, state.wordCount)
        assertFalse(state.task1Reached)
        assertFalse(state.task2Reached)
        assertEquals(0f, state.task1Progress, 0.0001f)
        assertEquals(0f, state.task2Progress, 0.0001f)
        assertEquals(150, state.wordsToNextMilestone)
        assertEquals(WritingMilestone.TASK_1_WORDS, state.nextMilestoneWords)
    }

    @Test
    fun negativeWordCountClampsSafelyToZero() {
        val state = WritingMilestone.evaluate(-5)
        assertEquals(0, state.wordCount)
        assertFalse(state.task1Reached)
        assertEquals(0f, state.task1Progress, 0.0001f)
        assertEquals(150, state.wordsToNextMilestone)
    }

    @Test
    fun at149WordsTask1IsNotYetReached() {
        val state = WritingMilestone.evaluate(149)
        assertFalse(state.task1Reached)
        assertFalse(state.task2Reached)
        assertEquals(149f / 150f, state.task1Progress, 0.0001f)
        assertEquals(149f / 250f, state.task2Progress, 0.0001f)
        assertEquals(1, state.wordsToNextMilestone)
        assertEquals(WritingMilestone.TASK_1_WORDS, state.nextMilestoneWords)
    }

    @Test
    fun at150WordsTask1IsReachedAndNextTargetIsTask2() {
        val state = WritingMilestone.evaluate(150)
        assertTrue(state.task1Reached)
        assertFalse(state.task2Reached)
        assertEquals(1f, state.task1Progress, 0.0001f)
        assertEquals(150f / 250f, state.task2Progress, 0.0001f)
        assertEquals(100, state.wordsToNextMilestone)
        assertEquals(WritingMilestone.TASK_2_WORDS, state.nextMilestoneWords)
    }

    @Test
    fun at249WordsTask2IsNotYetReached() {
        val state = WritingMilestone.evaluate(249)
        assertTrue(state.task1Reached)
        assertFalse(state.task2Reached)
        assertEquals(1, state.wordsToNextMilestone)
        assertEquals(WritingMilestone.TASK_2_WORDS, state.nextMilestoneWords)
    }

    @Test
    fun at250WordsBothMilestonesAreReached() {
        val state = WritingMilestone.evaluate(250)
        assertTrue(state.task1Reached)
        assertTrue(state.task2Reached)
        assertEquals(1f, state.task1Progress, 0.0001f)
        assertEquals(1f, state.task2Progress, 0.0001f)
        assertEquals(0, state.wordsToNextMilestone)
        assertEquals(null, state.nextMilestoneWords)
    }

    @Test
    fun at400WordsProgressClampsAtOne() {
        val state = WritingMilestone.evaluate(400)
        assertTrue(state.task1Reached)
        assertTrue(state.task2Reached)
        assertEquals(1f, state.task1Progress, 0.0001f)
        assertEquals(1f, state.task2Progress, 0.0001f)
        assertEquals(0, state.wordsToNextMilestone)
        assertEquals(null, state.nextMilestoneWords)
    }
}
