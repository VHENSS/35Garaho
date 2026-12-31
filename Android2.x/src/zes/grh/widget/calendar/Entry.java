package zes.grh.widget.calendar;

public final class Entry {
    public final long id;
    public final long begin;
    public final long end;
    public final String title;
    public final String time;

    public Entry(long id, long begin, long end, String title, String time) {
        this.id = id;
        this.begin = begin;
        this.end = end;
        this.title = title;
        this.time = time;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Entry)) return false;
        Entry other = (Entry) o;
        return id == other.id
            && begin == other.begin
            && end == other.end
            && (title != null ? title.equals(other.title) : other.title == null)
            && (time != null ? time.equals(other.time) : other.time == null);
    }

    @Override
    public int hashCode() {
        int r = (int) (id ^ (id >>> 32));
        r = 31 * r + (int) (begin ^ (begin >>> 32));
        r = 31 * r + (int) (end ^ (end >>> 32));
        r = 31 * r + (title != null ? title.hashCode() : 0);
        r = 31 * r + (time != null ? time.hashCode() : 0);
        return r;
    }
}
