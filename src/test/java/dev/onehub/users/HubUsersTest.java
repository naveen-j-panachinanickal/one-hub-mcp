package dev.onehub.users;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;

class HubUsersTest {

    @TempDir Path home;
    final List<String> removed = new ArrayList<>();

    HubUsers users() throws Exception {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("listener", (HubUsers.RemovalListener) removed::add);
        return new HubUsers(home, "Rio@Gmail.com", JsonMapper.builder().build(),
                beans.getBeanProvider(HubUsers.RemovalListener.class));
    }

    @Test
    void onlyTheOwnerAndAddedPeopleGetIn() throws Exception {
        HubUsers u = users();
        assertTrue(u.exists("rio@gmail.com"));
        assertFalse(u.exists("ravi@gmail.com"));
        assertEquals("ravi@gmail.com", u.add(" Ravi@Gmail.com "));
        assertTrue(users().exists("ravi@gmail.com"), "the list survives a restart");
    }

    @Test
    void rejectsNonEmailsAndDuplicates() throws Exception {
        HubUsers u = users();
        assertThrows(IllegalArgumentException.class, () -> u.add("ravi"));
        assertThrows(IllegalArgumentException.class, () -> u.add("../x@y.com"));
        assertThrows(IllegalArgumentException.class, () -> u.add("rio@gmail.com"));
    }

    @Test
    void removingSomeoneDeletesTheirFolderAndTellsApps() throws Exception {
        HubUsers u = users();
        u.add("ravi@gmail.com");
        Path theirs = home.resolve("users/ravi_at_gmail.com/gmail-tokens");
        Files.createDirectories(theirs);
        Files.writeString(theirs.resolve("StoredCredential"), "secret");
        assertTrue(u.remove("ravi@gmail.com"));
        assertFalse(Files.exists(home.resolve("users/ravi_at_gmail.com")));
        assertFalse(u.exists("ravi@gmail.com"));
        assertEquals(List.of("ravi@gmail.com"), removed);
        assertThrows(IllegalArgumentException.class, () -> u.remove("rio@gmail.com"));
    }

    @Test
    void readsTheOldPasswordUsersFileWithoutKeepingAnyone() throws Exception {
        Files.writeString(home.resolve("users.json"), "{\"users\":{\"ravi\":{\"salt\":\"a\",\"hash\":\"b\",\"created\":1}},\"invites\":{}}");
        assertEquals(1, users().list().size());
    }

    @Test
    void hubPasswordIsHashedCheckedAndLocksAfterWrongTries() throws Exception {
        HubUsers u = users();
        assertFalse(u.joinOpen());
        assertFalse(u.checkJoinPassword("anything-123"));
        assertThrows(IllegalArgumentException.class, () -> u.setJoinPassword("short"));
        u.setJoinPassword("share-this-123");
        HubUsers again = users();
        assertTrue(again.checkJoinPassword("share-this-123"));
        assertFalse(Files.readString(home.resolve("users.json")).contains("share-this-123"));
        for (int i = 0; i < 5; i++) again.checkJoinPassword("wrong-guess-" + i);
        assertThrows(IllegalStateException.class, () -> again.checkJoinPassword("share-this-123"));
        again.setJoinPassword("");
        assertFalse(users().joinOpen());
    }
}
