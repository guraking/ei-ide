package bench.support;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface RefreshTokenMapper {

    @Insert("INSERT INTO TB_REFRESH_TOKEN (TOKEN_HASH, USER_ID, EXPIRE_DT, USED_YN) VALUES (#{tokenHash}, #{userId}, #{expireDt}, 'N')")
    int insertToken(@Param("tokenHash") String tokenHash, @Param("userId") String userId, @Param("expireDt") LocalDateTime expireDt);

    @Update("UPDATE TB_REFRESH_TOKEN SET USED_YN = 'Y' WHERE TOKEN_HASH = #{tokenHash} AND USED_YN = 'N' AND EXPIRE_DT > #{now}")
    int useToken(@Param("tokenHash") String tokenHash, @Param("now") LocalDateTime now);

    @Select("SELECT USER_ID FROM TB_REFRESH_TOKEN WHERE TOKEN_HASH = #{tokenHash}")
    String selectUserId(@Param("tokenHash") String tokenHash);

    @Delete("DELETE FROM TB_REFRESH_TOKEN WHERE USER_ID = #{userId}")
    int deleteByUser(@Param("userId") String userId);
}
