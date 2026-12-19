package bench.support;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface StockMapper {
    /** 남은 수량이 모자라면 0 을 돌려준다. */
    @Update("UPDATE STOCK SET QTY = QTY - #{qty} WHERE PART_NO = #{partNo} AND QTY >= #{qty}")
    int decreaseStock(@Param("partNo") String partNo, @Param("qty") int qty);

    @Update("UPDATE STOCK SET QTY = QTY + #{qty} WHERE PART_NO = #{partNo}")
    int increaseStock(@Param("partNo") String partNo, @Param("qty") int qty);

    @Select("SELECT QTY FROM STOCK WHERE PART_NO = #{partNo}")
    Integer selectStock(@Param("partNo") String partNo);
}
