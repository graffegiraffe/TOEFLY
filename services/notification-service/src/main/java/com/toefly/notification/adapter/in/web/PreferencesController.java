package com.toefly.notification.adapter.in.web;

import com.toefly.notification.adapter.in.web.api.PreferencesApi;
import com.toefly.notification.adapter.in.web.dto.ChannelSwitches;
import com.toefly.notification.adapter.in.web.dto.NotificationPreferences;
import com.toefly.notification.adapter.in.web.dto.NotificationPreferencesRequest;
import com.toefly.notification.adapter.in.web.dto.NotificationType;
import com.toefly.notification.adapter.in.web.dto.QuietHours;
import com.toefly.notification.adapter.in.web.dto.TypePreference;
import com.toefly.notification.application.port.in.PreferenceUseCase;
import com.toefly.notification.application.port.in.PreferenceUseCase.PreferenceChange;
import com.toefly.notification.application.port.in.PreferenceUseCase.PreferenceView;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.preference.NotificationPreference;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** Settings → Notifications (AC-19.07.1, AC-19.07.2). */
@RestController
public class PreferencesController implements PreferencesApi {

    static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final PreferenceUseCase preferences;
    private final CurrentUser currentUser;

    public PreferencesController(PreferenceUseCase preferences, CurrentUser currentUser) {
        this.preferences = preferences;
        this.currentUser = currentUser;
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<NotificationPreferences> getNotificationPreferences() {
        var caller = currentUser.get();
        return respond(preferences.get(caller.userId(), caller.roles()));
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<NotificationPreferences> putNotificationPreferences(
            NotificationPreferencesRequest request, @Nullable String ifMatch) {
        Integer version = ETags.version(ifMatch);
        if (version == null) {
            throw new PreconditionRequiredException();
        }
        Map<com.toefly.notification.domain.notification.NotificationType, Map<NotificationChannel, Boolean>> channels =
                new LinkedHashMap<>();
        for (TypePreference type : request.getTypes()) {
            Map<NotificationChannel, Boolean> switches = new EnumMap<>(NotificationChannel.class);
            switches.put(NotificationChannel.EMAIL, type.getChannels().getEmail());
            switches.put(NotificationChannel.PUSH, type.getChannels().getPush());
            switches.put(NotificationChannel.IN_APP, type.getChannels().getInApp());
            channels.put(
                    com.toefly.notification.domain.notification.NotificationType.valueOf(
                            type.getType().getValue()),
                    switches);
        }
        var change = new PreferenceChange(
                channels,
                LocalTime.parse(request.getReminderTime(), HH_MM),
                new com.toefly.notification.domain.preference.QuietHours(
                        LocalTime.parse(request.getQuietHours().getStart(), HH_MM),
                        LocalTime.parse(request.getQuietHours().getEnd(), HH_MM)));
        var caller = currentUser.get();
        return respond(preferences.update(caller.userId(), caller.roles(), version, change));
    }

    private static ResponseEntity<NotificationPreferences> respond(PreferenceView view) {
        NotificationPreference preference = view.preference();
        NotificationPreferences body = new NotificationPreferences()
                .types(view.types().stream()
                        .map(type -> new TypePreference()
                                .type(NotificationType.fromValue(type.name()))
                                .channels(new ChannelSwitches()
                                        .email(preference.enabled(type, NotificationChannel.EMAIL))
                                        .push(preference.enabled(type, NotificationChannel.PUSH))
                                        .inApp(preference.enabled(type, NotificationChannel.IN_APP))))
                        .toList())
                .reminderTime(HH_MM.format(preference.reminderTime()))
                .quietHours(new QuietHours()
                        .start(HH_MM.format(preference.quietHours().start()))
                        .end(HH_MM.format(preference.quietHours().end())))
                .timezone(
                        "Z".equals(preference.zone().getId())
                                ? "UTC"
                                : preference.zone().getId())
                .hasPushDevice(view.hasPushDevice());
        return ResponseEntity.ok().eTag(ETags.of(preference.version())).body(body);
    }
}
