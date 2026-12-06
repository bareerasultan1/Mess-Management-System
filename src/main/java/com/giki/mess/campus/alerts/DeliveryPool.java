package com.giki.mess.campus.alerts;

import java.util.concurrent.*;

/** At most two database drains run per instance. A rejected offer leaves the work in PostgreSQL. */
public final class DeliveryPool implements AutoCloseable {
    private static final int WORKER_COUNT = 2;
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(WORKER_COUNT,WORKER_COUNT,0,TimeUnit.SECONDS,
        new SynchronousQueue<>(),Thread.ofPlatform().name("campus-delivery-",0).factory(),
        new ThreadPoolExecutor.AbortPolicy());

    public void offerDrains(Runnable drain) {
        for (int slot = 0; slot < WORKER_COUNT; slot++) {
            if (!offer(drain)) return;
        }
    }


    public boolean offer(Runnable drain) {
        try {
            workers.execute(drain);
            return true;
        } catch (RejectedExecutionException busy) {
            return false;
        }
    }
    @Override public void close() { workers.close(); }
}
