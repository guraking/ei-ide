package bench.support;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface UserMapper {
    @Select("SELECT * FROM TB_USER WHERE USER_ID = #{userId}")
    User selectUser(@Param("userId") String userId);

    @Select("SELECT ROLE_CD FROM TB_USER_ROLE WHERE USER_ID = #{userId} ORDER BY ROLE_CD")
    List<String> selectRoles(@Param("userId") String userId);

    @Update("UPDATE TB_USER SET PASSWORD = #{password}, PWD_CHG_DT = CURRENT_TIMESTAMP WHERE USER_ID = #{userId}")
    int updatePassword(@Param("userId") String userId, @Param("password") String password);
}
