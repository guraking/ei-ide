package bench.support;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface LogMapper {
    @Insert("INSERT INTO ACTION_LOG (MSG) VALUES (#{msg})")
    int insertLog(@Param("msg") String msg);

    @Select("SELECT MSG FROM ACTION_LOG ORDER BY LOG_ID")
    List<String> selectLogs();
}
