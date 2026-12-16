package com.turtlewiki.frpadmin.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("custom_domain")
public class CustomDomain {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tunnelId;
    private Long userId;
    private String domain;
    private String verifyToken;
    private Integer verified;
    private Long verifiedAt;
    private String certStatus;
    private Long certExpiresAt;
    private String certError;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
