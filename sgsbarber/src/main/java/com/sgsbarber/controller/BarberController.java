package com.sgsbarber.controller;

import com.sgsbarber.model.BarberModel;
import com.sgsbarber.service.BarberService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.lang.NonNull;

import java.util.List;
import java.util.Objects;
import java.net.URI;
import jakarta.servlet.http.HttpServletRequest;
import com.sgsbarber.repository.UserRepository;
import com.sgsbarber.model.UserModel;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/barbers")
public class BarberController {

    private final BarberService barberService;
    private final UserRepository users;

    public BarberController(BarberService barberService, UserRepository users) {
        this.barberService = barberService;
        this.users = users;
    }

    @GetMapping
    public ResponseEntity<List<BarberModel>> listBarbers() {
        return ResponseEntity.ok(barberService.listAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<BarberModel> getBarber(@PathVariable @NonNull Long id) {
        return ResponseEntity.ok(barberService.findById(id));
    }

    @PostMapping
    public ResponseEntity<BarberModel> createBarber(@RequestBody @NonNull BarberModel barber) {
        BarberModel saved = barberService.create(barber);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/{id}")
    public ResponseEntity<BarberModel> updateBarber(@PathVariable @NonNull Long id, @RequestBody @NonNull BarberModel barber) {
        return ResponseEntity.ok(barberService.update(id, barber));
    }

    // Only the owner or an administrator can edit professional profile fields.
    public record ProfileUpdate(String name, String specialty, List<String> specialties,
                                String photoUrl, String phone, String email) {}

    @PutMapping("/{id}/profile")
    @Transactional
    public BarberModel updateProfile(@PathVariable Long id, @RequestBody ProfileUpdate body,
                                     HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute("SGS_USER_ID") instanceof Long userId)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        UserModel user = users.findById(userId).orElse(null);
        if (user == null || !Boolean.TRUE.equals(user.getActive())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (!("admin".equals(user.getRole()) || ("barber".equals(user.getRole()) && Objects.equals(id, user.getBarberId())))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String name = bounded(body.name(), 120);
        if (name.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe o nome profissional.");
        String specialty = bounded(body.specialty(), 160);
        String photo = bounded(body.photoUrl(), 500);
        if (!photo.isEmpty()) {
            try {
                URI uri = URI.create(photo);
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use uma URL HTTPS de imagem.");
            }
        }
        String email = bounded(body.email(), 180);
        String phone = bounded(body.phone(), 30);
        List<String> specialties = body.specialties() == null ? List.of() : body.specialties();
        if (specialties.size() > 12) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Maximo de 12 especialidades.");
        specialties = specialties.stream().map(x -> bounded(x, 80)).filter(x -> !x.isEmpty()).distinct().toList();
        BarberModel barber = barberService.findById(id);
        barber.setName(name);
        barber.setSpecialty(specialty);
        barber.setSpecialties(specialties);
        barber.setPhotoUrl(photo);
        barber.setPhone(phone);
        barber.setEmail(email);
        // Preserve active status, commission and account credentials.
        return barberService.update(id, barber);
    }

    private static String bounded(String value, int max) {
        String text = value == null ? "" : value.trim();
        if (text.length() > max) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Campo acima do limite permitido.");
        return text;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBarber(@PathVariable @NonNull Long id) { barberService.delete(id); }
}
