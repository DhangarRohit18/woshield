package com.example.woshield;

import android.os.Bundle;
import android.text.Editable;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class EmergencyContactActivity extends AppCompatActivity implements ContactAdapter.OnContactActionListener {

    private TextInputEditText etEmergencyName, etEmergencyContact;
    private MaterialButton btnSaveContact;
    private RecyclerView rvContacts;
    private ContactAdapter adapter;
    private List<JSONObject> contactList;
    private int editingPosition = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_emergency_contact);

        etEmergencyName = findViewById(R.id.et_emergency_name);
        etEmergencyContact = findViewById(R.id.et_emergency_contact);
        btnSaveContact = findViewById(R.id.btn_save_contact);
        rvContacts = findViewById(R.id.rv_contacts);

        contactList = new ArrayList<>();
        loadContactsFromPrefs();

        adapter = new ContactAdapter(contactList, this);
        rvContacts.setLayoutManager(new LinearLayoutManager(this));
        rvContacts.setAdapter(adapter);

        EmergencyContactStore.hydrateFromFirestoreIfEmpty(this, restored -> {
            if (!isFinishing() && !isDestroyed()) {
                loadContactsFromPrefs();
                adapter.notifyDataSetChanged();
            }
        });

        btnSaveContact.setOnClickListener(v -> {
            String name = getTrimmedText(etEmergencyName);
            String number = getTrimmedText(etEmergencyContact);

            etEmergencyName.setError(null);
            etEmergencyContact.setError(null);

            String error = EmergencyContactStore.saveContact(this, contactList, editingPosition, name, number);
            if (error != null) {
                if (EmergencyContactValidator.ERROR_EMPTY_NAME.equals(error)
                        || EmergencyContactValidator.ERROR_EMAIL_IN_NAME.equals(error)) {
                    etEmergencyName.setError(error);
                    etEmergencyName.requestFocus();
                } else {
                    etEmergencyContact.setError(error);
                    etEmergencyContact.requestFocus();
                }
                Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
                return;
            }

            if (editingPosition == -1) {
                adapter.notifyItemInserted(contactList.size() - 1);
                Toast.makeText(this, "Emergency contact added", Toast.LENGTH_SHORT).show();
            } else {
                adapter.notifyItemChanged(editingPosition);
                editingPosition = -1;
                btnSaveContact.setText("ADD CONTACT");
                Toast.makeText(this, "Contact updated", Toast.LENGTH_SHORT).show();
            }
            clearFields();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadContactsFromPrefs();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void loadContactsFromPrefs() {
        contactList.clear();
        contactList.addAll(EmergencyContactStore.loadContacts(this));
    }

    private void saveContactsToPrefs() {
        EmergencyContactStore.saveContacts(this, contactList);
    }

    private String getTrimmedText(TextInputEditText field) {
        Editable text = field.getText();
        return text == null ? "" : text.toString().trim();
    }

    private void clearFields() {
        etEmergencyName.setText("");
        etEmergencyContact.setText("");
        etEmergencyName.setError(null);
        etEmergencyContact.setError(null);
    }

    @Override
    public void onEdit(int position, JSONObject contact) {
        etEmergencyName.setError(null);
        etEmergencyContact.setError(null);
        etEmergencyName.setText(contact.optString("name", ""));
        etEmergencyContact.setText(contact.optString("number", ""));
        editingPosition = position;
        btnSaveContact.setText("UPDATE CONTACT");
    }

    @Override
    public void onDelete(int position) {
        if (position < 0 || position >= contactList.size()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete Contact")
                .setMessage("Remove this emergency contact?")
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (position >= contactList.size()) {
                        return;
                    }
                    contactList.remove(position);
                    saveContactsToPrefs();
                    adapter.notifyItemRemoved(position);
                    if (editingPosition == position) {
                        clearFields();
                        editingPosition = -1;
                        btnSaveContact.setText("ADD CONTACT");
                    } else if (editingPosition > position) {
                        // Keep pointing to the same item after an earlier row is removed.
                        editingPosition--;
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
