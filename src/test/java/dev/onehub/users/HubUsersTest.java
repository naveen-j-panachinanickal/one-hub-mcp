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
        return new HubUsers(home, "rio", "owner-password-123", JsonMapper.builder().build(),
                beans.getBeanProvider(HubUsers.RemovalListener.class));
    }

    @Test
    void ownerSignsInWithHubPasswordWithOrWithoutName() throws Exception {
        HubUsers u = users();
        assertEquals("rio", u.authenticate("", "owner-password-123"));
        assertEquals("rio", u.authenticate("Rio", "owner-password-123"));
        assertNull(u.authenticate("rio", "wrong"));
    }

    @Test
    void inviteLetsFriendPickOwnPasswordOnce() throws Exception {
        HubUsers u = users();
        String token = u.invite("Ravi");
        assertEquals("ravi", u.invitedName(token));
        assertEquals("ravi", u.acceptInvite(token, "friend-pass-1"));
        assertEquals("ravi", u.authenticate("ravi", "friend-pass-1"));
        assertNull(u.authenticate("ravi", "owner-password-123"), "the owner's password must not open a friend's account");
        assertNull(u.invitedName(token), "an invite works only once");
        assertThrows(IllegalArgumentException.class, () -> u.acceptInvite(token, "another-pass-1"));
    }

    @Test
    void usersSurviveRestartWithoutPlainPasswordsOnDisk() throws Exception {
        String token = users().invite("ravi");
        users().acceptInvite(token, "friend-pass-1");
        assertEquals("ravi", users().authenticate("ravi", "friend-pass-1"));
        String saved = Files.readString(home.resolve("users.json"));
        assertFalse(saved.contains("friend-pass-1"));
        assertFalse(saved.contains(token));
    }

    @Test
    void rejectsShortPasswordsBadNamesAndDuplicates() throws Exception {
        HubUsers u = users();
        assertThrows(IllegalArgumentException.class, () -> u.invite("rio"));
        assertThrows(IllegalArgumentException.class, () -> u.invite("../etc"));
        String token = u.invite("ravi");
        assertThrows(IllegalArgumentException.class, () -> u.acceptInvite(token, "short"));
        u.acceptInvite(token, "friend-pass-1");
        assertThrows(IllegalArgumentException.class, () -> u.invite("ravi"));
    }

    @Test
    void removingAUserDeletesTheirFolderAndTellsApps() throws Exception {
        HubUsers u = users();
        u.acceptInvite(u.invite("ravi"), "friend-pass-1");
        Path theirs = home.resolve("users/ravi/gmail-tokens");
        Files.createDirectories(theirs);
        Files.writeString(theirs.resolve("StoredCredential"), "secret");
        assertTrue(u.remove("ravi"));
        assertFalse(Files.exists(home.resolve("users/ravi")));
        assertFalse(u.exists("ravi"));
        assertNull(u.authenticate("ravi", "friend-pass-1"));
        assertEquals(List.of("ravi"), removed);
        assertThrows(IllegalArgumentException.class, () -> u.remove("rio"));
    }

    @Test
    void ownerPasswordMustBeLong() {
        assertThrows(IllegalStateException.class, () -> new HubUsers(home, "rio", "short", JsonMapper.builder().build(),
                new DefaultListableBeanFactory().getBeanProvider(HubUsers.RemovalListener.class)));
    }
}
