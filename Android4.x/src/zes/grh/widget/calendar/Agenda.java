package zes.grh.widget.calendar;

import java.util.Collections;
import java.util.List;

public final class Agenda {
    public final List<Entry> events;
    public final boolean[] days;
    public final boolean missing;

    public Agenda() {
        this(Collections.<Entry>emptyList(), new boolean[31], false);
    }

    public Agenda(boolean missing) {
        this(Collections.<Entry>emptyList(), new boolean[31], missing);
    }

    public Agenda(List<Entry> events, boolean[] days) {
        this(events, days, false);
    }

    public Agenda(List<Entry> events, boolean[] days, boolean missing) {
        this.events = events != null ? events : Collections.<Entry>emptyList();
        this.days = days != null ? days : new boolean[31];
        this.missing = missing;
    }
}
