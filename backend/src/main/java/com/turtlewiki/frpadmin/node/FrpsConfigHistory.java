package com.turtlewiki.frpadmin.node;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("frps_config_history")
public class FrpsConfigHistory {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long nodeId;
    private String content;
    private String reason;
    private Long createdBy;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;
}
