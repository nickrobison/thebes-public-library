package com.nickrobison.tpl.metrics;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@ApplicationScoped
public class ImportMetrics {
    private final AtomicLong accepted = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    public void accepted() {
        accepted.incrementAndGet();
    }

    public void completed() {
        completed.incrementAndGet();
    }

    public void failed() {
        failed.incrementAndGet();
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> snap = new HashMap<>();
        snap.put("accepted", accepted.get());
        snap.put("completed", completed.get());
        snap.put("failed", failed.get());
        return snap;
    }
}
