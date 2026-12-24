package moa;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 예제가 스프링 빈으로 받는 것(dataSource · sqlSessionFactory)을 메모리 DB(H2, Oracle 모드)로 준다. */
public final class Support {

    private static final String URL = "jdbc:h2:mem:moa;DB_CLOSE_DELAY=-1;MODE=Oracle";

    private Support() {
    }

    public static DataSource dataSource() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL(URL);
        ds.setUser("sa");
        return ds;
    }

    /** 작업 폴더 mapper/*.xml 을 읽는다. namespace 끝 이름이 예제 안 인터페이스면 그 인터페이스로 묶는다. */
    public static SqlSessionFactory sqlSessionFactory(Class<?> owner) throws Exception {
        Configuration c = new Configuration(new Environment("moa", new JdbcTransactionFactory(), dataSource()));
        c.setMapUnderscoreToCamelCase(true);
        c.setCallSettersOnNulls(true);
        c.setJdbcTypeForNull(org.apache.ibatis.type.JdbcType.NULL);
        for (Class<?> type : owner.getDeclaredClasses()) {
            c.getTypeAliasRegistry().registerAlias(type.getSimpleName(), type);
        }
        Path dir = Paths.get("mapper");
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.xml")) {
                for (Path f : files) {
                    String xml = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                    for (Class<?> type : owner.getDeclaredClasses()) {
                        xml = xml.replaceAll("namespace=\"[\\w.]*\\b" + type.getSimpleName() + "\"", "namespace=\"" + type.getName().replace("$", "\\$") + "\"");
                    }
                    new XMLMapperBuilder(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), c, f.toString(), c.getSqlFragments()).parse();
                }
            }
        }
        return new SqlSessionFactoryBuilder().build(c);
    }
}
