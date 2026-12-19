package bench.support;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface PartMapper {
    @Insert("INSERT INTO PART (PART_NO, PART_NM, CAR_TYPE, QTY, USE_YN) VALUES (#{partNo}, #{partNm}, #{carType}, #{qty}, COALESCE(#{useYn}, 'Y'))")
    int insertPart(Part part);

    @Update("UPDATE PART SET PART_NM = #{partNm}, CAR_TYPE = #{carType}, QTY = #{qty} WHERE PART_NO = #{partNo}")
    int updatePart(Part part);

    @Update("UPDATE PART SET QTY = #{qty} WHERE PART_NO = #{partNo}")
    int updateQty(@Param("partNo") String partNo, @Param("qty") int qty);

    @Delete("DELETE FROM PART WHERE PART_NO = #{partNo}")
    int deletePart(@Param("partNo") String partNo);

    @Select("SELECT PART_NO, PART_NM, CAR_TYPE, QTY, USE_YN FROM PART WHERE PART_NO = #{partNo}")
    Part selectPart(@Param("partNo") String partNo);

    @Select("SELECT PART_NO, PART_NM, CAR_TYPE, QTY, USE_YN FROM PART ORDER BY PART_NO")
    List<Part> selectParts();

    @Select("SELECT COUNT(*) FROM PART")
    int countParts();
}
