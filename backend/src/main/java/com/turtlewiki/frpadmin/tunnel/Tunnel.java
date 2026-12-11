package com.turtlewiki.frpadmin.tunnel;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("tunnel")
public class Tunnel {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private Long nodeId;
    private Long clientId;
    private String name;
    private String proxyName;
    private String type;
    private String localIp;
    private Integer localPort;
    private Integer remotePort;
    private String subdomain;
    private String customDomains;
    private Integer encryption;
    private Integer compression;
    private String bandwidthLimit;
    private Integer autoDisabled;
    private String disabledReason;
    private Long autoDisabledAt;
    private String status;
    private String runtimeStatus;
    private Long lastOnlineAt;
    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
