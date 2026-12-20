package com.sslx.aqas.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sslx.aqas.entity.AnalysisRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AnalysisRecordMapper extends BaseMapper<AnalysisRecord> {

    @Select("SELECT date(created_at) AS date, COUNT(*) AS count " +
            "FROM analysis_record WHERE created_at >= #{start} " +
            "GROUP BY date(created_at) ORDER BY 1")
    List<Map<String, Object>> countDaily(@Param("start") LocalDateTime start);
}