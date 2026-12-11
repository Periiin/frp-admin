package com.turtlewiki.frpadmin.monitor;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface TrafficSampleMapper extends BaseMapper<TrafficSample> {

    @Select("""
            SELECT * FROM traffic_sample
            WHERE tunnel_id = #{tunnelId}
            ORDER BY id DESC
            LIMIT 1
            """)
    TrafficSample lastByTunnel(@Param("tunnelId") Long tunnelId);

    @Select("""
            SELECT sampled_at AS sampledAt,
                   in_bytes   AS inBytes,
                   out_bytes  AS outBytes
            FROM traffic_sample
            WHERE tunnel_id = #{tunnelId} AND sampled_at >= #{from}
            ORDER BY sampled_at
            """)
    List<Map<String, Object>> sampleSince(@Param("tunnelId") Long tunnelId,
                                          @Param("from") long from);

    @Delete("DELETE FROM traffic_sample WHERE sampled_at < #{before}")
    int deleteBefore(@Param("before") long before);
}
