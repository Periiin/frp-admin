package com.turtlewiki.frpadmin.client;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("frp_client")
public class FrpClient {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private Long nodeId;
    private String name;
    private String agentKeyHash;
    private String agentMessage;
    private Long agentAppliedAt;
    private Long lastSeenAt;
    private String lastSeenIp;
    private String version;
    private String status;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
