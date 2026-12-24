package bench.support;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MenuAuthMapper {
    @Select("SELECT rm.MENU_ID, MAX(rm.READ_YN) AS READ_YN, MAX(rm.CREATE_YN) AS CREATE_YN, MAX(rm.UPDATE_YN) AS UPDATE_YN, MAX(rm.DELETE_YN) AS DELETE_YN"
            + " FROM TB_USER_ROLE ur, TB_ROLE_MENU rm WHERE ur.ROLE_CD = rm.ROLE_CD AND ur.USER_ID = #{userId} AND rm.MENU_ID = #{menuId} GROUP BY rm.MENU_ID")
    MenuAuth selectAuth(@Param("userId") String userId, @Param("menuId") String menuId);
}
