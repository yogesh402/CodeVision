package codevision.runtime;

import com.sun.management.ThreadMXBean;
import java.lang.management.*;
import java.lang.reflect.Method;

/**
 * Runs inside the measured child JVM. Invokes the user's main method and prints one marker line with
 * the bytes the program really allocated, CPU/wall time and peak heap use.
 */
public final class Probe {
    public static final String MARK = "@@CODEVISION@@";

    public static void main(String[] a) throws Exception {
        Class<?> c = Class.forName(a[0]);
        Method main = c.getMethod("main", String[].class);
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        long alloc0 = mx.getThreadAllocatedBytes(tid), cpu0 = mx.getCurrentThreadCpuTime(), t0 = System.nanoTime();
        try {
            main.invoke(null, (Object) new String[0]);
        } catch (java.lang.reflect.InvocationTargetException e) {
            e.getCause().printStackTrace();
        }
        long wall = System.nanoTime() - t0, cpu = mx.getCurrentThreadCpuTime() - cpu0;
        long alloc = mx.getThreadAllocatedBytes(tid) - alloc0;
        long peak = 0;
        for (MemoryPoolMXBean p : ManagementFactory.getMemoryPoolMXBeans())
            if (p.getType() == MemoryType.HEAP) peak += p.getPeakUsage().getUsed();
        System.out.flush();
        System.out.println();
        System.out.println(MARK + "allocated=" + alloc + ";cpuNs=" + cpu + ";wallNs=" + wall + ";peakHeap=" + peak);
    }
}
