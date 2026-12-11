package com.turtlewiki.frpadmin.alert;

public final class AlertSettingsDtos {

    private AlertSettingsDtos() {
    }

    public record Response(
            boolean enabled,
            boolean nodeOffline,
            boolean tunnelOffline,
            int trafficThresholdMb,
            String webhookUrl,
            String webhookType,
            String webhookSecret,
            boolean emailEnabled,
            String emailHost,
            int emailPort,
            String emailUsername,
            String emailPassword,
            String emailFrom,
            String emailTo,
            boolean emailSsl) {
    }

    public record Request(
            boolean enabled,
            boolean nodeOffline,
            boolean tunnelOffline,
            int trafficThresholdMb,
            String webhookUrl,
            String webhookType,
            String webhookSecret,
            boolean emailEnabled,
            String emailHost,
            int emailPort,
            String emailUsername,
            String emailPassword,
            String emailFrom,
            String emailTo,
            boolean emailSsl) {
    }
}
