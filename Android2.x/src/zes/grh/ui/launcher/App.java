package zes.grh.ui.launcher;

import android.content.ComponentName;

public final class App {
    public final ComponentName component;
    public final String name;
    public final String key;
    public final String group;
    public final String id;

    public App(ComponentName component, String name) {
        this(component, name, name, "#");
    }

    public App(ComponentName component, String name, String key, String group) {
        this.component = component;
        this.name = name != null ? name : "";
        this.key = key != null ? key : this.name;
        this.group = group != null ? group : "#";
        this.id = component.flattenToString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof App)) return false;
        App a = (App) o;
        return component.equals(a.component)
            && name.equals(a.name)
            && key.equals(a.key)
            && group.equals(a.group);
    }

    @Override
    public int hashCode() {
        int r = component.hashCode();
        r = 31 * r + name.hashCode();
        r = 31 * r + key.hashCode();
        r = 31 * r + group.hashCode();
        return r;
    }

    @Override
    public String toString() {
        return "App(component=" + component + ", name=" + name + ", key=" + key + ", group=" + group + ")";
    }
}
