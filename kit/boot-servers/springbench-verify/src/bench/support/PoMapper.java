package bench.support;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface PoMapper {
    @Insert("INSERT INTO PO (PO_NO, VENDOR_CD, STATUS, AMOUNT) VALUES (#{poNo}, #{vendorCd}, #{status}, COALESCE(#{amount}, 0))")
    int insertPo(Po po);

    @Insert("INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, ORDER_QTY) VALUES (#{poNo}, #{lineNo}, #{partNo}, #{orderQty})")
    int insertPoLine(PoLine line);

    @Update("UPDATE PO SET STATUS = #{status} WHERE PO_NO = #{poNo}")
    int updateStatus(@Param("poNo") String poNo, @Param("status") String status);

    @Select("SELECT PO_NO, VENDOR_CD, STATUS, AMOUNT FROM PO WHERE PO_NO = #{poNo}")
    Po selectPo(@Param("poNo") String poNo);

    @Select("SELECT PO_NO, LINE_NO, PART_NO, ORDER_QTY FROM PO_LINE WHERE PO_NO = #{poNo} ORDER BY LINE_NO")
    List<PoLine> selectLines(@Param("poNo") String poNo);
}
