package com.turtlewiki.frpadmin.node;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("port_pool")
public class PortPool {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long nodeId;
    private Integer startPort;
    private Integer endPort;
    private Integer enabled;
    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;
}
