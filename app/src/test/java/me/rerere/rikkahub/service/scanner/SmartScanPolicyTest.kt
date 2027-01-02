package me.rerere.rikkahub.service.scanner

import org.junit.Assert.*
import org.junit.Test

class SmartScanPolicyTest {
    private val id = "f0c13043-3526-45ef-bda9-2eff1b338b6d"
    private val job = SmartScanJob(id, "0c13f13f-8b77-4185-ae36-f07cbf3517fb", SmartScanPolicy.digest("request"), "hi", SmartScanPolicy.digest("attachment"), SmartScanPhase.QUEUED)
    @Test fun receiptBindsRequestAndAttachment() {
        assertTrue(SmartScanPolicy.sameReceipt(job, "request", "attachment"))
        assertFalse(SmartScanPolicy.sameReceipt(job, "different", "attachment"))
        assertFalse(SmartScanPolicy.sameReceipt(job, "request", "other"))
        assertFalse(SmartScanPolicy.sameReceipt(job, "request", ""))
    }
    @Test fun queuedClaimAndProcessRecreationRemainSameRevision() {
        val running = requireNotNull(SmartScanPolicy.claim(job, 0))
        assertEquals(SmartScanPhase.RUNNING, running.phase)
        assertEquals(running, SmartScanPolicy.claim(running, 0))
        assertNull(SmartScanPolicy.claim(job, 1))
        assertNull(SmartScanPolicy.claim(job.copy(phase=SmartScanPhase.DELETED), 0))
        assertNull(SmartScanPolicy.claim(job.copy(attachmentDigest=""), 0))
    }
    @Test fun cancelledRevisionCannotBeCompletedAndRetryIsNewRevision() {
        val running = requireNotNull(SmartScanPolicy.claim(job, 0))
        val cancelled = SmartScanPolicy.cancel(running.copy(onlineAuthorized=true), false)
        assertFalse(cancelled.onlineAuthorized)
        assertNull(SmartScanPolicy.complete(cancelled,0,"late","",emptyList(),"Success","Success"))
        val retry = requireNotNull(SmartScanPolicy.retry(cancelled))
        assertEquals(2L,retry.revision)
        assertNull(SmartScanPolicy.claim(retry, 0))
    }
    @Test fun deletionClearsOnlyResultAndPreservesLocalConsentMarker() {
        val done = requireNotNull(SmartScanPolicy.complete(requireNotNull(SmartScanPolicy.claim(job,0)),0,"local result","OCR",listOf(SmartScanLabel("x",0.8f)),"Success","Success"))
        val deleted = SmartScanPolicy.cancel(done.copy(onlineAuthorized=true), true)
        assertEquals(job.id,deleted.id); assertEquals(job.attachmentDigest,deleted.attachmentDigest)
        assertEquals(SmartScanPhase.DELETED,deleted.phase); assertFalse(deleted.onlineAuthorized)
        assertEquals("",deleted.ocrText); assertEquals("",deleted.summary); assertTrue(deleted.labels.isEmpty())
        assertNull(SmartScanPolicy.retry(deleted))
    }
    @Test fun boundedResultsAndFiniteLabels() {
        val complete = requireNotNull(SmartScanPolicy.complete(requireNotNull(SmartScanPolicy.claim(job,0)),0,"s".repeat(6000),"t".repeat(20000),listOf(SmartScanLabel("good",0.5f),SmartScanLabel("bad",Float.NaN)),"Success","Success"))
        assertEquals(4000,complete.summary.length); assertEquals(16000,complete.ocrText.length)
        assertEquals(listOf(SmartScanLabel("good",0.5f)),complete.labels)
        assertFalse(complete.onlineAuthorized)
    }
    @Test fun limitsNeverEvictConsentMarkers() {
        assertTrue(SmartScanPolicy.validId(id)); assertFalse(SmartScanPolicy.validId("not-id"))
        assertFalse(SmartScanPolicy.canPrepare(List(SmartScanPolicy.MAX_ACTIVE){job}))
        assertFalse(SmartScanPolicy.canPrepare(List(SmartScanPolicy.MAX_ROWS){job.copy(phase=SmartScanPhase.DELETED)}))
    }
    @Test fun onlyUnacceptedPreparedRowsExpireAtTheBound() {
        val waiting = job.copy(phase=SmartScanPhase.WAITING_RECEIPT, createdAtMs=1000)
        assertFalse(SmartScanPolicy.expiredWaiting(waiting,1000+SmartScanPolicy.WAITING_TTL_MS-1))
        assertTrue(SmartScanPolicy.expiredWaiting(waiting,1000+SmartScanPolicy.WAITING_TTL_MS))
        assertTrue(SmartScanPolicy.expiredWaiting(waiting,999))
        assertFalse(SmartScanPolicy.expiredWaiting(job.copy(createdAtMs=1000),Long.MAX_VALUE))
    }
    @Test fun adminLimitsFailClosedAndRetentionOnlyExpiresCompletedCache() {
        assertEquals(SmartScanAdminLimits(), SmartScanAdminLimits(-1, -2, 99).validated())
        val done = job.copy(phase=SmartScanPhase.COMPLETED, completedAtMs=1000)
        val limit = SmartScanAdminLimits(60,7,6)
        val day = 24*60*60_000L
        assertFalse(done.expiredCache(1000+7*day-1,limit))
        assertTrue(done.expiredCache(1000+7*day,limit))
        assertFalse(done.expiredCache(1000+7*day,SmartScanAdminLimits()))
        assertFalse(done.copy(phase=SmartScanPhase.RUNNING).expiredCache(Long.MAX_VALUE,limit))
        assertFalse(done.copy(completedAtMs=0).expiredCache(Long.MAX_VALUE,limit))
    }
    private val session = "5037947b-7d4c-43f4-8d8e-c4e5b0dd7cc9"
    private val token = "f768d5f0-42fb-4be7-8cf1-b48a2d677356"
    private val nextToken = "95992892-c87b-46c3-b240-5f8e859aa770"
    private fun overview() = requireNotNull(SmartScanPolicy.beginOverview(job.copy(phase=SmartScanPhase.COMPLETED),0,token,session))
    @Test fun overviewClaimRequiresCompletedRevisionAndRejectsDuplicate() {
        assertNull(SmartScanPolicy.beginOverview(job,0,token,session))
        val complete = job.copy(phase=SmartScanPhase.COMPLETED)
        assertNull(SmartScanPolicy.beginOverview(complete,1,token,session))
        assertNull(SmartScanPolicy.beginOverview(complete,0,"not-uuid",session))
        val claimed = overview()
        assertEquals(token,claimed.overviewToken)
        assertNull(SmartScanPolicy.beginOverview(claimed,0,nextToken,session))
        val done = requireNotNull(SmartScanPolicy.finishOverview(claimed,0,token,session,"Actual text answer"))
        assertEquals("Actual text answer",done.overviewText)
        assertEquals(SmartScanOverviewPhase.COMPLETED,done.overviewPhase)
        assertEquals("",done.overviewToken)
        assertNull(SmartScanPolicy.beginOverview(done,0,nextToken,session))
    }
    @Test fun overviewCompletionOnlyExactTokenRevisionSessionAndNotDeleted() {
        val claimed = overview()
        assertNull(SmartScanPolicy.finishOverview(claimed,0,nextToken,session,"other answer"))
        assertNull(SmartScanPolicy.finishOverview(claimed,1,token,session,"late answer"))
        assertNull(SmartScanPolicy.finishOverview(claimed,0,token,nextToken,"old session"))
        val deleted = SmartScanPolicy.cancel(claimed,true)
        assertEquals(SmartScanOverviewPhase.NONE,deleted.overviewPhase)
        assertEquals("",deleted.overviewText)
        assertNull(SmartScanPolicy.finishOverview(deleted,0,token,session,"late answer"))
    }
    @Test fun overviewRestartNeverResendsAndOnlyExplicitRetryGetsNewToken() {
        val claimed = overview()
        assertEquals(claimed, SmartScanPolicy.recoverOverview(claimed,session))
        val interrupted = SmartScanPolicy.recoverOverview(claimed,nextToken)
        assertEquals(SmartScanOverviewPhase.FAILED,interrupted.overviewPhase)
        assertEquals("interrupted",interrupted.overviewError)
        assertEquals("",interrupted.overviewToken)
        val retried = requireNotNull(SmartScanPolicy.beginOverview(interrupted,0,nextToken,nextToken))
        assertNull(SmartScanPolicy.finishOverview(retried,0,token,session,"late old answer"))
    }
    @Test fun overviewMissingOrOversizedResultDoesNotPretendSuccess() {
        val claimed = overview()
        for (result in listOf(null," ","a".repeat(16001))) {
            val failed = requireNotNull(SmartScanPolicy.finishOverview(claimed,0,token,session,result))
            assertEquals(SmartScanOverviewPhase.FAILED,failed.overviewPhase); assertEquals("",failed.overviewText)
            assertFalse(failed.onlineAuthorized)
        }
    }
    @Test fun explicitSameScanFollowUpRetainsPreviousAnswerAcrossFailureAndRetry() {
        val done = requireNotNull(SmartScanPolicy.finishOverview(overview(),0,token,session,"First answer"))
        assertNull(SmartScanPolicy.beginOverview(done,0,nextToken,session))
        val next = requireNotNull(SmartScanPolicy.beginOverview(done,0,nextToken,session,replaceCompleted=true))
        assertEquals("First answer",next.overviewPreviousText)
        assertEquals("",next.overviewText)
        assertNull(SmartScanPolicy.beginOverview(next,0,token,session,replaceCompleted=true))
        val failed = requireNotNull(SmartScanPolicy.finishOverview(next,0,nextToken,session,null))
        assertEquals("First answer",failed.overviewPreviousText)
        val retry = requireNotNull(SmartScanPolicy.beginOverview(failed,0,token,session))
        val finished = requireNotNull(SmartScanPolicy.finishOverview(retry,0,token,session,"New answer"))
        assertEquals("First answer",finished.overviewPreviousText)
        assertEquals("New answer",finished.overviewText)
        val third = requireNotNull(SmartScanPolicy.beginOverview(finished,0,nextToken,session,replaceCompleted=true))
        assertEquals("New answer",third.overviewPreviousText)
        assertEquals("",SmartScanPolicy.cancel(third,true).overviewPreviousText)
    }

    @Test fun explicitOcrSameScanRevisionAndTokenCannotOverwriteVisualOrAiEvidence() {
        val visual = job.copy(phase = SmartScanPhase.COMPLETED, labels = listOf(SmartScanLabel("Plant", .8f)),
            ocrStatus = "NotRequested", overviewText = "AI answer", onlineAuthorized = false)
        assertFalse(SmartScanPolicy.ocrActive(visual))
        assertNull(SmartScanPolicy.requestOcr(job,0,token))
        assertNull(SmartScanPolicy.requestOcr(visual,1,token))
        val queued = requireNotNull(SmartScanPolicy.requestOcr(visual,0,token))
        assertTrue(SmartScanPolicy.localWorkActive(queued))
        assertEquals(visual.id,queued.id); assertEquals(visual.revision,queued.revision)
        assertNull(SmartScanPolicy.requestOcr(queued,0,nextToken))
        assertNull(SmartScanPolicy.claimOcr(queued,0,nextToken))
        val running = requireNotNull(SmartScanPolicy.claimOcr(queued,0,token))
        assertNull(SmartScanPolicy.finishOcr(running,1,token,"late","Success"))
        val done = requireNotNull(SmartScanPolicy.finishOcr(running,0,token,"WHEAT 123","Success"))
        assertEquals("WHEAT 123",done.ocrText)
        assertEquals("Success",done.ocrStatus); assertEquals("",done.ocrToken)
        assertEquals(visual.labels,done.labels); assertEquals(visual.overviewText,done.overviewText)
        assertFalse(done.onlineAuthorized); assertEquals(SmartScanPhase.COMPLETED,done.phase)
        assertNull(SmartScanPolicy.requestOcr(done,0,nextToken))
    }
    @Test fun explicitOcrCancelAndDeleteRejectLateNativeCallbackAndReleaseOnlyOcr() {
        val visual = job.copy(phase = SmartScanPhase.COMPLETED, ocrStatus = "NotRequested")
        val queued = requireNotNull(SmartScanPolicy.requestOcr(visual,0,token))
        val running = requireNotNull(SmartScanPolicy.claimOcr(queued,0,token))
        assertTrue(SmartScanPolicy.currentOcrClaim(running,0,token,visual.attachmentDigest))
        assertFalse(SmartScanPolicy.currentOcrClaim(queued,0,token,visual.attachmentDigest))
        assertFalse(SmartScanPolicy.currentOcrClaim(running,1,token,visual.attachmentDigest))
        assertFalse(SmartScanPolicy.currentOcrClaim(running,0,nextToken,visual.attachmentDigest))
        assertFalse(SmartScanPolicy.currentOcrClaim(running,0,token,"different-attachment"))
        val stopped = requireNotNull(SmartScanPolicy.stopOcr(running,0,token,false))
        assertFalse(SmartScanPolicy.currentOcrClaim(stopped,0,token,visual.attachmentDigest))
        assertEquals("NotRequested",stopped.ocrStatus); assertEquals(visual.phase,stopped.phase)
        assertNull(SmartScanPolicy.finishOcr(stopped,0,token,"late","Success"))
        val deleted = SmartScanPolicy.cancel(running,true)
        assertEquals("",deleted.ocrToken)
        assertFalse(SmartScanPolicy.currentOcrClaim(deleted,0,token,visual.attachmentDigest))
        assertNull(SmartScanPolicy.finishOcr(deleted,0,token,"late","Success"))
        assertFalse(SmartScanPolicy.canPrepare(List(SmartScanPolicy.MAX_ACTIVE){queued}))
    }
}
