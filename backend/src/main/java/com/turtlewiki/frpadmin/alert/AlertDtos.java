package com.turtlewiki.frpadmin.alert;

public final class AlertDtos {

    private AlertDtos() {
    }

    public record EventResponse(
            Long id,
            String type,
            String level,
            String targetType,
            Long targetId,
            String title,
            String message,
            String status,
            String notifyStatus,
            Long notifiedAt,
            Long createdAt,
            Long closedAt) {

        public static EventResponse from(AlertEvent event) {
            return new EventResponse(
                    event.getId(),
                    event.getType(),
                    event.getLevel(),
                    event.getTargetType(),
                    event.getTargetId(),
                    event.getTitle(),
                    event.getMessage(),
                    event.getStatus(),
                    event.getNotifyStatus(),
                    event.getNotifiedAt(),
                    event.getCreatedAt(),
                    event.getClosedAt());
        }
    }

    public record Summary(long openCount) {
    }

    public record TestResponse(java.util.List<String> results) {
    }
}
