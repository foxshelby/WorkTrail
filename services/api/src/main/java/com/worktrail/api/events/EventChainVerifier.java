package com.worktrail.api.events;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class EventChainVerifier {

    public VerificationResult verify(String vaultId, List<EventEnvelope> events) {
        Map<String, ChainState> chains = new LinkedHashMap<>();
        Map<String, String> eventOwners = new HashMap<>();

        for (EventEnvelope event : events) {
            ChainState state = chains.computeIfAbsent(event.deviceId(), ChainState::new);
            List<String> errors = state.errors;

            if (!vaultId.equals(event.vaultId())) {
                errors.add(event.eventId() + ": vaultId does not match the request path");
            }
            if (event.payload() == null || !event.payload().isObject()) {
                errors.add(event.eventId() + ": payload must be a JSON object");
            }
            String previousOwner = eventOwners.putIfAbsent(event.eventId(), event.deviceId());
            if (previousOwner != null) {
                errors.add(event.eventId() + ": duplicate eventId");
            }

            try {
                String expected = EventHash.compute(event);
                if (!expected.equals(event.hash())) {
                    errors.add(event.eventId() + ": hash does not match the canonical event");
                }
            } catch (IllegalArgumentException exception) {
                errors.add(event.eventId() + ": " + exception.getMessage());
            }

            if (state.last == null) {
                state.firstSeq = event.seq();
                state.partial = event.seq() != 1
                        || !EventHash.GENESIS_PREV_HASH.equals(event.prevHash());
            } else {
                if (event.seq() != state.last.seq() + 1) {
                    errors.add(event.eventId() + ": seq must be " + (state.last.seq() + 1)
                            + " after " + state.last.seq());
                }
                if (!event.prevHash().equals(state.last.hash())) {
                    errors.add(event.eventId() + ": prevHash does not match the previous event hash");
                }
            }

            state.last = event;
            state.count++;
        }

        List<ChainResult> results = chains.values().stream()
                .map(ChainState::toResult)
                .toList();
        boolean valid = results.stream().allMatch(ChainResult::valid);
        return new VerificationResult(valid, events.size(), results);
    }

    private static final class ChainState {

        private final String deviceId;
        private final List<String> errors = new ArrayList<>();
        private long firstSeq;
        private boolean partial;
        private int count;
        private EventEnvelope last;

        private ChainState(String deviceId) {
            this.deviceId = deviceId;
        }

        private ChainResult toResult() {
            return new ChainResult(
                    deviceId,
                    count,
                    firstSeq,
                    last == null ? 0 : last.seq(),
                    partial,
                    errors.isEmpty(),
                    List.copyOf(errors));
        }
    }
}
