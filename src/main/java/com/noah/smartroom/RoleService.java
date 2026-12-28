package com.noah.smartroom;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Quan ly nguoi dung va quyen. Luu ra file JSON de chay lai server khong mat.
 * Moi nguoi co mot so thu tu ngan (#1, #2...) de chu phong goi lenh cho de.
 */
@Service
public class RoleService {

    private static final Logger log = LoggerFactory.getLogger(RoleService.class);

    /** Mot nguoi dung. */
    public record Member(String id, int no, String name, Role role) {
        Member withRole(Role r) {
            return new Member(id, no, name, r);
        }
    }

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Map<String, Member> members = new LinkedHashMap<>();

    @Value("${room.roles-file:roles.json}")
    private String filePath;

    @Value("${zalo.chat-id:}")
    private String configuredOwner;

    @PostConstruct
    public synchronized void load() {
        File f = new File(filePath);
        if (f.exists()) {
            try {
                List<Member> list = json.readValue(f, new TypeReference<List<Member>>() { });
                list.forEach(m -> members.put(m.id(), m));
                log.info("Da tai {} nguoi dung tu {}", members.size(), f.getAbsolutePath());
            } catch (Exception e) {
                log.error("Khong doc duoc {}: {}", filePath, e.getMessage());
            }
        }
        // Chu phong co dinh trong cau hinh luon la OWNER
        if (configuredOwner != null && !configuredOwner.isBlank()) {
            Member m = members.get(configuredOwner);
            if (m == null) {
                members.put(configuredOwner, new Member(configuredOwner, nextNo(), "Chủ phòng", Role.OWNER));
            } else if (m.role() != Role.OWNER) {
                members.put(configuredOwner, m.withRole(Role.OWNER));
            }
            save();
        }
    }

    private void save() {
        try {
            json.writeValue(new File(filePath), new ArrayList<>(members.values()));
        } catch (Exception e) {
            log.error("Khong ghi duoc {}: {}", filePath, e.getMessage());
        }
    }

    private int nextNo() {
        return members.values().stream().mapToInt(Member::no).max().orElse(0) + 1;
    }

    public synchronized Optional<Member> get(String id) {
        return Optional.ofNullable(members.get(id));
    }

    public synchronized Optional<Member> byNo(int no) {
        return members.values().stream().filter(m -> m.no() == no).findFirst();
    }

    public synchronized boolean hasOwner() {
        return members.values().stream().anyMatch(m -> m.role() == Role.OWNER);
    }

    /** Them nguoi moi voi role cho truoc; tra ve nguoi do. */
    public synchronized Member add(String id, String name, Role role) {
        Member m = members.get(id);
        if (m == null) {
            m = new Member(id, nextNo(), name, role);
        } else {
            m = new Member(id, m.no(), name, role);
        }
        members.put(id, m);
        save();
        return m;
    }

    /** Doi role cua nguoi co so thu tu `no`. Khong doi duoc role cua chu phong. */
    public synchronized Optional<Member> setRole(int no, Role role) {
        Optional<Member> m = byNo(no);
        if (m.isEmpty() || m.get().role() == Role.OWNER) {
            return Optional.empty();
        }
        Member updated = m.get().withRole(role);
        members.put(updated.id(), updated);
        save();
        return Optional.of(updated);
    }

    /** Xoa han nguoi co so thu tu `no`. Khong xoa duoc chu phong. */
    public synchronized Optional<Member> remove(int no) {
        Optional<Member> m = byNo(no);
        if (m.isEmpty() || m.get().role() == Role.OWNER) {
            return Optional.empty();
        }
        members.remove(m.get().id());
        save();
        return m;
    }

    public synchronized List<Member> all() {
        return new ArrayList<>(members.values());
    }

    public synchronized List<String> idsWith(java.util.function.Predicate<Role> filter) {
        return members.values().stream()
                .filter(m -> filter.test(m.role()))
                .map(Member::id)
                .collect(Collectors.toList());
    }
}
