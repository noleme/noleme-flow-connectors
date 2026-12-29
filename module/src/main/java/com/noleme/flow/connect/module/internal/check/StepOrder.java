package com.noleme.flow.connect.module.internal.check;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @param steps each after those that it follows. Those in a loop, or after one, are left out
 * @param loops the steps that follow themselves
 */
record StepOrder(List<String> steps, List<String> loops)
{
    /**
     * Without a recursion, since a flow may be a chain of thousands.
     *
     * @param follows the steps that each one follows
     */
    static StepOrder of(Map<String, Set<String>> follows)
    {
        Map<String, List<String>> followers = new HashMap<>();
        Map<String, Integer> missing = new HashMap<>();
        follows.forEach((name, from) -> {
            missing.put(name, from.size());
            from.forEach(other -> followers.computeIfAbsent(other, _ -> new ArrayList<>()).add(name));
        });
        var ready = new ArrayDeque<>(follows.keySet().stream().filter(name -> missing.get(name) == 0).toList());
        List<String> order = new ArrayList<>();
        while (!ready.isEmpty())
        {
            var name = ready.poll();
            order.add(name);
            for (String follower : followers.getOrDefault(name, List.of()))
            {
                if (missing.merge(follower, -1, Integer::sum) == 0)
                    ready.add(follower);
            }
        }
        return new StepOrder(order, follows.keySet().stream().filter(name -> missing.get(name) > 0 && followsItself(name, follows)).toList());
    }

    private static boolean followsItself(String name, Map<String, Set<String>> follows)
    {
        var seen = new HashSet<String>();
        var next = new ArrayDeque<>(follows.get(name));
        while (!next.isEmpty())
        {
            var one = next.poll();
            if (one.equals(name))
                return true;
            if (seen.add(one))
                next.addAll(follows.get(one));
        }
        return false;
    }
}
