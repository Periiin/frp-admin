package com.turtlewiki.frpadmin.monitor;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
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

    @Select("""
            SELECT day       AS day,
                   in_bytes  AS inBytes,
                   out_bytes AS outBytes
            FROM traffic_daily
            WHERE tunnel_id = #{tunnelId} AND day >= #{from}
            ORDER BY day
            """)
    List<Map<String, Object>> dailyByTunnel(@Param("tunnelId") Long tunnelId,
                                            @Param("from") String from);

    @Select("""
            SELECT COALESCE(in_bytes, 0) + COALESCE(out_bytes, 0) AS total
            FROM traffic_daily
            WHERE tunnel_id = #{tunnelId} AND day = #{day}
            """)
    Long totalByTunnel(@Param("tunnelId") Long tunnelId, @Param("day") String day);

    @Select("""
            SELECT COALESCE(SUM(td.in_bytes + td.out_bytes), 0) AS total
            FROM traffic_daily td
            JOIN tunnel t ON t.id = td.tunnel_id
            WHERE t.user_id = #{userId} AND td.day >= #{fromDay}
            """)
    Long monthUsageByUser(@Param("userId") Long userId, @Param("fromDay") String fromDay);

    @Insert("""
            INSERT INTO traffic_daily(tunnel_id, day, in_bytes, out_bytes)
            VALUES(#{tunnelId}, #{day}, #{inBytes}, #{outBytes})
            ON CONFLICT(tunnel_id, day) DO UPDATE SET
                in_bytes  = in_bytes  + excluded.in_bytes,
                out_bytes = out_bytes + excluded.out_bytes
            """)
    void upsert(@Param("tunnelId") Long tunnelId,
                @Param("day") String day,
                @Param("inBytes") long inBytes,
                @Param("outBytes") long outBytes);

    @Delete("DELETE FROM traffic_daily WHERE day < #{before}")
    int deleteBefore(@Param("before") String before);
}
