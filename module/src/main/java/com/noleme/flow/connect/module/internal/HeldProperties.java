package com.noleme.flow.connect.module.internal;

import java.time.Duration;

/**
 * @param betweenLooks how long a stream on hold sleeps before it looks whether to go on. In between, its place is for the other steps
 */
record HeldProperties(Duration betweenLooks)
{
    static final HeldProperties DEFAULT = new HeldProperties(Duration.ofMillis(100));
}
