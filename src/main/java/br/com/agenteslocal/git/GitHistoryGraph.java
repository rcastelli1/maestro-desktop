package br.com.agenteslocal.git;

import java.util.ArrayList;
import java.util.List;

/** Assigns stable lanes to a topologically sorted commit list, including merge parents. */
public final class GitHistoryGraph {
    public record Edge(int from, int to) { }
    public record Row(GitHistoryService.Commit commit, int lane, boolean incoming,
                      List<Integer> through, List<Edge> parents) { }
    public record Layout(List<Row> rows, int lanes) { }

    private GitHistoryGraph() { }

    public static Layout layout(List<GitHistoryService.Commit> commits) {
        List<String> active = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        int maximum = 1;
        for (GitHistoryService.Commit commit : commits) {
            int lane = active.indexOf(commit.hash());
            boolean incoming = lane >= 0;
            if (!incoming) {
                lane = free(active);
                put(active, lane, commit.hash());
            }
            List<Integer> through = new ArrayList<>();
            for (int i = 0; i < active.size(); i++)
                if (i != lane && active.get(i) != null) through.add(i);
            active.set(lane, null);
            List<Edge> edges = new ArrayList<>();
            for (int i = 0; i < commit.parents().size(); i++) {
                String parent = commit.parents().get(i);
                int target = active.indexOf(parent);
                if (target < 0) {
                    target = i == 0 && active.get(lane) == null ? lane : free(active);
                    put(active, target, parent);
                }
                edges.add(new Edge(lane, target));
            }
            maximum = Math.max(maximum, Math.max(active.size(), lane + 1));
            rows.add(new Row(commit, lane, incoming, List.copyOf(through), List.copyOf(edges)));
            while (!active.isEmpty() && active.getLast() == null) active.removeLast();
        }
        return new Layout(List.copyOf(rows), maximum);
    }

    private static int free(List<String> active) {
        int hole = active.indexOf(null);
        return hole >= 0 ? hole : active.size();
    }

    private static void put(List<String> active, int lane, String hash) {
        if (lane == active.size()) active.add(hash);
        else active.set(lane, hash);
    }
}
