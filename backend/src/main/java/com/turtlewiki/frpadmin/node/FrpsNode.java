package com.turtlewiki.frpadmin.node;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("frps_node")
public class FrpsNode {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;
    private String serverAddr;
    private Integer bindPort;
    private String adminAddr;
    private Integer adminPort;
    private String adminUser;
    private String adminPasswordCipher;
    private String tokenCipher;
    private Integer vhostHttpPort;
    private String subdomainHost;
    private Integer applyEnabled;
    private String status;
    private String version;
    private Long lastCheckedAt;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
