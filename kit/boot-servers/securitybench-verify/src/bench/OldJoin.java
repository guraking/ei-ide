package bench;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** H2 2.x 는 Oracle 의 (+) 를 못 읽는다. 테이블이 둘인 (+) 쿼리를 LEFT JOIN 으로 바꿔 돌린다(예제 글은 그대로). */
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
public class OldJoin implements Interceptor {

    private static final Pattern FROM = Pattern.compile("FROM (\\w+ \\w+)\\s*, (\\w+ \\w+)\\s+WHERE (.*?)(\\s+(?:GROUP|ORDER) BY .*)?$");

    @Override
    public Object intercept(Invocation call) throws Throwable {
        BoundSql bound = ((StatementHandler) call.getTarget()).getBoundSql();
        Matcher m = FROM.matcher(bound.getSql());
        if (bound.getSql().contains("(+)") && m.find()) {
            StringBuilder on = new StringBuilder("1 = 1");
            StringBuilder where = new StringBuilder("1 = 1");
            for (String c : m.group(3).split("\\s+AND\\s+")) {
                (c.contains("(+)") ? on : where).append(" AND ").append(c.replace("(+)", ""));
            }
            Field sql = BoundSql.class.getDeclaredField("sql");
            sql.setAccessible(true);
            sql.set(bound, bound.getSql().substring(0, m.start()) + "FROM " + m.group(1) + " LEFT JOIN " + m.group(2) + " ON " + on
                    + " WHERE " + where + (m.group(4) == null ? "" : m.group(4)));
        }
        return call.proceed();
    }
}
