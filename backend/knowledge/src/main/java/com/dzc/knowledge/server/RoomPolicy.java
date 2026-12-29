package com.dzc.knowledge.server;

import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.server.BusinessQuery.Failure;
import com.dzc.knowledge.server.QueryPlan.Filters;
import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RoomPolicy {
    private static final Pattern MINIMUM = Pattern.compile("(?:最低消费|低消|起订)\\s*(?:为|是|[:：])?\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern CAPACITY = Pattern.compile("(?:最多|最大包间|仅|只能|限|可容纳|上限)[^\\d一二两三四五六七八九十]{0,6}([\\d一二两三四五六七八九十]+)\\s*[人位]");

    private RoomPolicy() {}

    static void check(Restaurant shop, Filters f, List<Failure> issues) {
        if (f.task() == QueryPlan.Task.DETAIL || !shop.has("private_room")
                || !(f.requiresRoom() || f.totalBudget() != null || f.facilities().contains("private_room")
                && f.facilities().stream().filter(code -> !"private_room".equals(code)).noneMatch(shop::has))) {
            return;
        }
        String note = shop.note("private_room");
        Matcher minimum = MINIMUM.matcher(note);
        if (f.totalBudget() != null && minimum.find()
                && new BigDecimal(minimum.group(1)).compareTo(f.totalBudget()) > 0) {
            issues.add(new Failure("包间最低消费", false));
        }
        Matcher capacity = CAPACITY.matcher(note);
        if (f.people() != null && capacity.find() && number(capacity.group(1)) < f.people()) {
            issues.add(new Failure("包间容量", false));
        }
        if (note.matches(".*(暂停|不可用|不提供|已取消|暂无).*")) {
            issues.add(new Failure("包间资料冲突", true));
        }
    }

    static int number(String raw) {
        String s = raw.replace('两', '二');
        if (s.matches("\\d+")) {
            return Integer.parseInt(s);
        }
        int ten = s.indexOf('十');
        if (ten < 0) {
            return "零一二三四五六七八九".indexOf(s);
        }
        return (ten == 0 ? 1 : number(s.substring(0, ten))) * 10
                + (ten == s.length() - 1 ? 0 : number(s.substring(ten + 1)));
    }
}
