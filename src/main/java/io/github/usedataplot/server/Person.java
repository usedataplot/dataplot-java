package io.github.usedataplot.server;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** One person, for as long as you need them: usually one request. */
public final class Person {
    private final DataPlotClient client;
    private Who who;
    private String groupId;

    Person(DataPlotClient client, Who who) {
        this.client = client;
        String userId = who != null && Rules.isId(who.userId) ? who.userId : null;
        String anonymousId = who != null && Rules.isId(who.anonymousId) ? who.anonymousId : null;
        if (userId == null && anonymousId == null) anonymousId = UUID.randomUUID().toString();
        this.who =
                Who.user(userId)
                        .anonymousId(anonymousId)
                        .ip(who == null ? null : who.ip)
                        .userAgent(who == null ? null : who.userAgent);
    }

    /** Records that they did something. */
    public void track(String event) {
        track(event, null);
    }

    /** Records that they did something. */
    public synchronized void track(String event, Map<String, ?> properties) {
        emit(event, properties, null, null);
    }

    /** Records that they did something, with a name and a description for your team. */
    public synchronized void track(Event event) {
        if (event == null) return;
        String name = Rules.text(event.name, Rules.NAME_LENGTH);
        String id = event.id == null && name != null ? Rules.toId(name) : event.id;
        String description = Rules.text(event.description, Rules.DESCRIPTION_LENGTH);
        emit(id, event.properties, name, description);
    }

    /** Says who they are. What they did with this anonymous ID becomes theirs. */
    public void identify(String userId) {
        identify(userId, null);
    }

    /** The same, and says more about them. */
    public synchronized void identify(String userId, Map<String, ?> traits) {
        if (!Rules.isId(userId)) return;
        // An anonymous ID belongs to one person.
        if (who.userId != null && !who.userId.equals(userId)) reset();
        who = Who.user(userId).anonymousId(who.anonymousId).ip(who.ip).userAgent(who.userAgent);
        emit("$identify", traits, null, null);
    }

    /** Puts them in a group, such as a company. Later events of this person carry it. */
    public void group(String groupId) {
        group(groupId, null);
    }

    /** The same, and says more about the group. */
    public synchronized void group(String groupId, Map<String, ?> traits) {
        if (!Rules.isId(groupId)) return;
        this.groupId = groupId;
        Map<String, Object> properties = new LinkedHashMap<>();
        if (traits != null) properties.putAll(traits);
        properties.put("group_id", groupId);
        emit("$group", properties, null, null);
    }

    /** Forgets them and starts a new anonymous ID. */
    public synchronized void reset() {
        String anonymousId = UUID.randomUUID().toString();
        who = Who.anonymous(anonymousId).ip(who.ip).userAgent(who.userAgent);
        groupId = null;
    }

    private void emit(String event, Map<String, ?> properties, String name, String description) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("group_id", groupId);
        details.put("event_name", name);
        details.put("event_description", description);
        client.emit(event, who, properties, details);
    }
}
