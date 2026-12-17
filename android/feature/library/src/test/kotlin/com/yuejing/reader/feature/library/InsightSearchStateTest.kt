package com.yuejing.reader.feature.library

import com.yuejing.reader.core.data.InsightFailure
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Test

class InsightSearchStateTest {
    @Test fun filteredEmptyPageCanHaveMoreResults() {
        val page = com.yuejing.reader.core.data.InsightResponse(last = 2)
        assertEquals(true, page.hasNext(1))
        assertEquals(false, page.hasNext(2))
        assertEquals(InsightProblem.DAILY, insightProblem(InsightFailure(429, daily = true)))
    }

    @Test fun onlyAccessFailuresRequestAnotherCode() {
        assertEquals(InsightProblem.ACCESS, insightProblem(InsightFailure(401)))
        assertEquals(InsightProblem.ACCESS, insightProblem(InsightFailure(403)))
        assertEquals(InsightProblem.LIMITED, insightProblem(InsightFailure(429)))
        assertEquals(InsightProblem.UNAVAILABLE, insightProblem(InsightFailure(404)))
        assertEquals(InsightProblem.OTHER, insightProblem(InsightFailure(503)))
    }

    @Test fun connectionFailuresAreNotEmptyResults() {
        assertEquals(InsightProblem.NETWORK, insightProblem(UnknownHostException()))
        assertEquals(InsightProblem.TIMEOUT, insightProblem(SocketTimeoutException()))
        assertEquals(InsightProblem.TIMEOUT, insightProblem(InsightFailure(504)))
    }
}
