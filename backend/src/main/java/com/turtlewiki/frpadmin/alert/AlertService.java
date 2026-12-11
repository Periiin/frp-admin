package com.turtlewiki.frpadmin.alert;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.common.PageResult;
import com.turtlewiki.frpadmin.settings.SettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AlertService {

    private final AlertEventMapper eventMapper;
    private final SettingsService settingsService;
    private final AlertNotifier notifier;

    public boolean raise(String type, String level, String targetType, Long targetId,
                         String title, String message, String dedupKey) {
        if (!settingsService.getBoolean(SettingsService.ALERT_ENABLED, false)) {
            return false;
        }
        if ("NODE_OFFLINE".equals(type)
                && !settingsService.getBoolean(SettingsService.ALERT_NODE_OFFLINE, true)) {
            return false;
        }
        if ("TUNNEL_OFFLINE".equals(type)
                && !settingsService.getBoolean(SettingsService.ALERT_TUNNEL_OFFLINE, true)) {
            return false;
        }
        if (StringUtils.hasText(dedupKey)) {
            long open = eventMapper.selectCount(new LambdaQueryWrapper<AlertEvent>()
                    .eq(AlertEvent::getDedupKey, dedupKey)
                    .eq(AlertEvent::getStatus, "OPEN"));
            if (open > 0) {
                return false;
            }
        }

        AlertEvent event = new AlertEvent();
        event.setType(type);
        event.setLevel(level);
        event.setTargetType(targetType);
        event.setTargetId(targetId);
        event.setTitle(title);
        event.setMessage(message);
        event.setStatus("OPEN");
        event.setDedupKey(dedupKey);
        eventMapper.insert(event);
        notifier.notify(event);
        return true;
    }

    public void resolve(String type, String targetType, Long targetId) {
        List<AlertEvent> openEvents = eventMapper.selectList(new LambdaQueryWrapper<AlertEvent>()
                .eq(AlertEvent::getType, type)
                .eq(AlertEvent::getTargetType, targetType)
                .eq(AlertEvent::getTargetId, targetId)
                .eq(AlertEvent::getStatus, "OPEN"));
        for (AlertEvent event : openEvents) {
            close(event);
            notifier.notifyRecovered(event);
        }
    }

    public void resolveById(Long id) {
        AlertEvent event = eventMapper.selectById(id);
        if (event == null) {
            throw new BizException(404, "告警不存在");
        }
        if ("OPEN".equals(event.getStatus())) {
            close(event);
            notifier.notifyRecovered(event);
        }
    }

    public PageResult<AlertDtos.EventResponse> page(String status, String type, int page, int size) {
        Page<AlertEvent> pager = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 100));
        LambdaQueryWrapper<AlertEvent> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(status)) {
            query.eq(AlertEvent::getStatus, status.trim().toUpperCase());
        }
        if (StringUtils.hasText(type)) {
            query.eq(AlertEvent::getType, type.trim().toUpperCase());
        }
        query.orderByDesc(AlertEvent::getId);
        Page<AlertEvent> result = eventMapper.selectPage(pager, query);
        return new PageResult<>(
                result.getRecords().stream().map(AlertDtos.EventResponse::from).toList(),
                result.getTotal(),
                pager.getCurrent(),
                pager.getSize());
    }

    public long countOpen() {
        return eventMapper.selectCount(new LambdaQueryWrapper<AlertEvent>()
                .eq(AlertEvent::getStatus, "OPEN"));
    }

    private void close(AlertEvent event) {
        long now = System.currentTimeMillis();
        eventMapper.update(null, new LambdaUpdateWrapper<AlertEvent>()
                .eq(AlertEvent::getId, event.getId())
                .set(AlertEvent::getStatus, "CLOSED")
                .set(AlertEvent::getClosedAt, now));
        event.setStatus("CLOSED");
        event.setClosedAt(now);
    }
}
