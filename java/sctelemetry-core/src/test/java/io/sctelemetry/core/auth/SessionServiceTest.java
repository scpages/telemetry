package io.sctelemetry.core.auth;

import io.sctelemetry.core.config.Config;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SessionServiceTest {

    // Config() with no JNDI and no env vars generates a random session secret — fine for roundtrip tests.
    private SessionService session;

    @BeforeEach
    void setUp() {
        session = new SessionService(new Config());
    }

    @Test
    void stateRoundtrip() {
        String state = session.makeState();
        assertTrue(session.checkState(state));
    }

    @Test
    void tamperedStateRejected() {
        String state = session.makeState();
        // Flip the last two characters of the HMAC suffix
        String tampered = state.substring(0, state.length() - 2) + "xx";
        assertFalse(session.checkState(tampered));
    }

    @Test
    void stateWithNoSignatureRejected() {
        // A value without the trailing dot-MAC is not a valid signed token
        assertFalse(session.checkState("abc123nodot"));
    }

    @Test
    void emptyStateRejected() {
        assertFalse(session.checkState(""));
    }

    @Test
    void nullStateRejected() {
        assertFalse(session.checkState(null));
    }

    @Test
    void differentSecretsProduceDifferentHmac() {
        // Two Config() instances will have different random secrets
        SessionService other = new SessionService(new Config());
        String state = session.makeState();
        // A state signed with one key should not validate with a different key
        // (This could technically pass if two SecureRandom outputs match, but that's astronomically unlikely)
        assertFalse(other.checkState(state));
    }
}
