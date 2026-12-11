package com.turtlewiki.frpadmin.monitor;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("traffic_sample")
public class TrafficSample {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tunnelId;
    private Long sampledAt;
    private Long inBytes;
    private Long outBytes;
    private Integer connCount;
    private Long cumulativeIn;
    private Long cumulativeOut;
}
