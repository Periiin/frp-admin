package com.turtlewiki.frpadmin.monitor;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface TrafficDailyMapper {

    @Select("""
            SELECT COALESCE(SUM(in_bytes), 0)  AS inBytes,
                   COALESCE(SUM(out_bytes), 0) AS outBytes
            FROM traffic_daily
            WHERE day = #{day}
            """)
    Map<String, Object> sumByDay(@Param("day") String day);

    @Select("""
            SELECT day                         AS day,
                   COALESCE(SUM(in_bytes), 0)  AS inBytes,
                   COALESCE(SUM(out_bytes), 0) AS outBytes
            FROM traffic_daily
            WHERE day >= #{from}
            GROUP BY day
            ORDER BY day
            """)
    List<Map<String, Object>> dailySince(@Param("from") String from);
}
