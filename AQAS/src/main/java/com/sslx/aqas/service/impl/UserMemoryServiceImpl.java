package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.sslx.aqas.entity.User;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.service.DeepSeekService;
import com.sslx.aqas.service.UserMemoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserMemoryServiceImpl implements UserMemoryService {

    private static final int MAX_LEN = 800;
    private static final int SNIPPET_MAX = 1500;

    private final UserMapper userMapper;
    private final DeepSeekService deepSeekService;
    private final ThreadPoolTaskExecutor memoryExecutor;

    @Override
    public String getMemory(Long userId) {
        User user = userMapper.selectById(userId);
        return user != null && user.getMemory() != null ? user.getMemory() : "";
    }

    @Override
    public void updateMemory(Long userId, String memory) {
        String value = truncate(memory == null ? "" : memory);
        UpdateWrapper<User> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", userId).set("memory", value);
        userMapper.update(null, wrapper);
    }

    @Override
    public void extractAndMergeAsync(Long userId, String snippet) {
        if (userId == null || snippet == null || snippet.isBlank()) {
            return;
        }
        String bounded = snippet.length() > SNIPPET_MAX ? snippet.substring(0, SNIPPET_MAX) : snippet;
        try {
            memoryExecutor.execute(() -> doMerge(userId, bounded));
        } catch (TaskRejectedException e) {
            log.warn("记忆提取被拒绝（队列满），userId={}", userId);
        }
    }

    /** 运行在 memory- 线程，userId 由调用方传入（SecurityContext 不跨线程）。 */
    private void doMerge(Long userId, String snippet) {
        try {
            String old = getMemory(userId);
            List<DeepSeekService.ChatMessage> messages = new ArrayList<>();
            messages.add(new DeepSeekService.ChatMessage("system",
                    "你是用户记忆管理器。根据【已有记忆】和【本次对话片段】更新一份不超过800字的用户画像。" +
                    "输出格式为键值对：每行一条 \"键\":\"值\"，例如 \"城市\":\"郑州新郑\"、\"疾病\":\"鼻炎，湿疹\"。" +
                    "只允许使用以下固定键：敏感人群、疾病、城市、敏感因素、居住、室温、湿度、通风、净化、穿衣、护肤、用药、床品、清洁、外出、污染源。" +
                    "对话中出现某键的相关信息才记录该键，未出现的键一律不输出，不得自创键；值用精炼短语。" +
                    "值只记该用户区别于他人的信息：自身状况、个人偏好与设定数值、自有物品、明确陈述的个人习惯；对谁都一样的通用常识与做法建议（如取暖不直吹、电热毯睡前预热上床关、按期换滤网、新衣洗后穿）一律不记。" +
                    "严禁记录解释说明、健康建议、国标/WHO标准、科普知识，这些由知识库提供，不属于用户特征。" +
                    "同键合并更新值；已有记忆中不在固定键表内的键就近归入固定键；用户手动编辑的特征必须保留；去重精炼，不要编造。" +
                    "直接输出键值对纯文本，每行一条，不要解释或Markdown，不超过800字；若无新特征则原样输出已有记忆。"));
            messages.add(new DeepSeekService.ChatMessage("user",
                    "【已有记忆】\n" + (old.isEmpty() ? "（空）" : old) + "\n\n【本次对话片段】\n" + snippet));

            String merged = deepSeekService.chat(messages).getContent();
            if (merged == null || merged.isBlank()) {
                return;
            }
            merged = truncate(merged.trim());

            // CAS：仅当记忆仍等于读取到的旧值时写入，避免覆盖并发的手动编辑
            LambdaUpdateWrapper<User> wrapper = new LambdaUpdateWrapper<>();
            wrapper.eq(User::getId, userId);
            if (old.isEmpty()) {
                wrapper.and(w -> w.isNull(User::getMemory).or().eq(User::getMemory, ""));
            } else {
                wrapper.eq(User::getMemory, old);
            }
            wrapper.set(User::getMemory, merged);
            int rows = userMapper.update(null, wrapper);
            if (rows == 0) {
                log.info("记忆已被并发修改，跳过本次合并 userId={}", userId);
            }
        } catch (Exception e) {
            log.warn("记忆提取合并失败 userId={}: {}", userId, e.getMessage());
        }
    }

    @Override
    public String buildMemoryPromptBlock(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        if (user.getMemory() != null && !user.getMemory().isBlank()) {
            b.append("【用户记忆】\n").append(user.getMemory().trim()).append("\n");
        }
        List<String> sp = user.getSensitivePeople();
        List<String> hf = user.getHealthFocus();
        if (sp != null && !sp.isEmpty()) {
            b.append("敏感人群：").append(String.join("、", sp)).append("\n");
        }
        if (hf != null && !hf.isEmpty()) {
            b.append("健康关注：").append(String.join("、", hf)).append("\n");
        }
        if (user.getRoomArea() != null) {
            b.append("房间面积：").append(user.getRoomArea()).append("㎡\n");
        }
        if (user.getVentilation() != null && !user.getVentilation().isBlank()) {
            b.append("通风：").append(user.getVentilation()).append("\n");
        }
        if (user.getEnvironmentType() != null && !user.getEnvironmentType().isBlank()) {
            b.append("环境类型：").append(user.getEnvironmentType()).append("\n");
        }
        if (b.length() == 0) {
            return "";
        }
        return b.append("\n请结合以上用户背景给出更个性化的建议。\n\n").toString();
    }

    private String truncate(String s) {
        return s.length() > MAX_LEN ? s.substring(0, MAX_LEN) : s;
    }
}