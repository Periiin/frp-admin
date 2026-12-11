package com.turtlewiki.frpadmin.alert;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("alert_event")
public class AlertEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String type;
    private String level;
    private String targetType;
    private Long targetId;
    private String title;
    private String message;
    private String status;
    private String dedupKey;
    private String notifyStatus;
    private Long notifiedAt;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;

    private Long closedAt;
}
