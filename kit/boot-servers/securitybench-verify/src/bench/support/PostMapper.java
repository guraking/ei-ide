package bench.support;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface PostMapper {
    @Select("SELECT * FROM TB_POST WHERE POST_NO = #{postNo}")
    Post selectPost(@Param("postNo") int postNo);

    @Select("SELECT * FROM TB_POST ORDER BY POST_NO")
    List<Post> selectPosts();

    @Update("UPDATE TB_POST SET TITLE = #{title} WHERE POST_NO = #{postNo}")
    int updateTitle(@Param("postNo") int postNo, @Param("title") String title);
}
