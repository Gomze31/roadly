package fr.roadly.core.location

import org.junit.Test

class FreshLocationTest {
    @Test fun cachedLocationCannotReplaceLiveFix() {
        check(freshLocation(20000, 20050, null))
        check(!freshLocation(19500, 20050, 20000))
        check(!freshLocation(20000, 20050, 20000))
        check(!freshLocation(1000, 20050, null))
        check(!freshLocation(21000, 20050, null))
    }
}
